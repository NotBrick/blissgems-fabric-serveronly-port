package com.notbrick.blissgems;

import net.minecraft.world.entity.projectile.Projectile;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import com.notbrick.blissgems.mixin.EntityAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Flux: the charged beam and its charging station, grounding, flashbang, kinetic burst and conduction. */
final class FluxGem extends Gem {
    private static final int CYAN = 0x00FFFF;
    private static final int DARK_CYAN = 0x008B8B;
    private static final EquipmentSlot[] ARMOR =
            {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

    private static final Set<UUID> CHARGING = new HashSet<>();
    private static final Map<UUID, Integer> TICKS = new HashMap<>();
    private static final Map<UUID, Flow> FLOW = new HashMap<>();

    FluxGem() {
        super("flux");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        switch (slot) {
            case PRIMARY -> beam(player);
            case SECONDARY -> {
                // Tier 1 has no Ground, so this click runs Static Burst instead.
                if (tier < 2) {
                    staticBurst(player);
                } else {
                    ground(player);
                }
            }
            case TERTIARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    flashbang(player);
                }
            }
            case QUATERNARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    kineticBurst(player);
                }
            }
            case QUINARY -> staticBurst(player);
            default -> {
            }
        }
    }

    // ---- static burst ----

    private static final Set<UUID> ABSORBING = new HashSet<>();
    private static final Map<UUID, Double> STORED = new HashMap<>();

    /** Records damage taken during the window and puts it on the next melee hit after it. */
    private static void staticBurst(ServerPlayer player) {
        if (!Abilities.canUse(player, "flux-static-burst")) {
            return;
        }
        int seconds = Config.getInt("abilities.durations.flux-static-burst", 5);
        UUID id = player.getUUID();
        ABSORBING.add(id);
        STORED.remove(id);
        Fx.soundTo(player, "block.beacon.activate", 1.0, 2.0);
        Fx.particles(Fx.level(player), "electric_spark", player.position().add(0, 1, 0), 60, 0.6, 0.8, 0.6, 0.1);
        Scheduler.later(seconds * 20, () -> {
            if (ABSORBING.remove(id)) {
                double stored = STORED.getOrDefault(id, 0.0);
                Abilities.tell(player, stored > 0
                        ? String.format(Locale.ROOT, "\u00a7b\u26a1 \u00a7oStatic Burst charged: +%.1f HP on your "
                                + "next melee hit!", stored)
                        : "\u00a7b\u26a1 \u00a7oStatic Burst faded without absorbing anything.");
            }
        });
        Abilities.usedFor(player, "flux-static-burst", seconds);
        Abilities.announce(player, "Static Burst");
    }

    // ---- battery ----

    private static double number(ServerPlayer player, String key) {
        String value = PlayerData.extra(player, key);
        return value == null ? 0 : Double.parseDouble(value);
    }

    private static void number(ServerPlayer player, String key, double value) {
        PlayerData.setExtra(player, key, Double.toString(value));
    }

    static double watts(ServerPlayer player) {
        return number(player, "flux-watts");
    }

    static void setWatts(ServerPlayer player, double watts) {
        number(player, "flux-watts", Math.max(0, Math.min(maxWatts(), watts)));
    }

    static double charge(ServerPlayer player) {
        return number(player, "flux-charge");
    }

    static double maxWatts() {
        return Math.max(1, Config.getInt("abilities.flux-charging.max-watts", 2_000_000));
    }

    private static double maxBeam() {
        return Config.getDouble("abilities.flux-charging.beam-max-charge", 200.0);
    }

    private static void setCharging(ServerPlayer player, boolean charging) {
        if (!charging) {
            if (CHARGING.remove(player.getUUID())) {
                Abilities.tell(player, "\u00a7cCharging paused!");
            }
        } else if (watts(player) <= 0) {
            Abilities.tell(player, "\u00a7cYou don't have enough energy to charge!");
        } else {
            CHARGING.add(player.getUUID());
            TICKS.put(player.getUUID(), 0);
            Abilities.tell(player, "\u00a7aCharging started!");
            Fx.soundTo(player, "block.beacon.activate", 0.7, 1.8);
        }
    }

    @Override
    boolean charging(ServerPlayer player) {
        return CHARGING.contains(player.getUUID());
    }

    @Override
    void tick(ServerPlayer player) {
        moving(player);
        if (!CHARGING.contains(player.getUUID())) {
            return;
        }
        if (!player.isAlive()) {
            return;
        }
        if (!has(player)) {
            CHARGING.remove(player.getUUID());
            Abilities.tell(player, "\u00a7cCharging paused! (Must hold Flux Gem)");
            return;
        }
        double watts = watts(player);
        double beam = charge(player);
        double max = maxBeam();
        if (watts <= 0) {
            CHARGING.remove(player.getUUID());
            Abilities.tell(player, String.format(Locale.ROOT,
                    "\u00a7b\ud83d\udd2e \u00a7bYou ran out of watts, your gem is charged at \u00a7e%.2f%%", beam));
            return;
        }
        if (beam >= max) {
            CHARGING.remove(player.getUUID());
            Abilities.tell(player, String.format(Locale.ROOT,
                    "\u00a7b\u26a1\u00a7l Maximum beam charge reached! \u00a7e(%.0f%%)", beam));
            Fx.soundTo(player, "item.trident.thunder", 1.0, 1.4);
            return;
        }
        double maxWatts = maxWatts();
        double rate = Config.getDouble("abilities.flux-charging.charge-per-tick", 0.667);
        double transfer = Math.min(rate, Math.min(watts / maxWatts * 100, max - beam));
        double next = beam + transfer;
        double left = Math.max(0, watts - transfer / 100 * maxWatts);
        number(player, "flux-charge", next);
        number(player, "flux-watts", left);

        int ticks = TICKS.merge(player.getUUID(), 1, Integer::sum);
        if (ticks % 20 == 0) {
            double hurt = next > 181 ? 10 : next > 161 ? 8 : next > 141 ? 6 : next > 121 ? 4 : next > 101 ? 2 : 0;
            if (hurt > 0) {
                Fx.trueDamage(player, player, hurt
                        * Config.getDouble("abilities.flux-beam.overcharge-self-damage-multiplier", 1.0));
            }
        }
        if (beam < 100 && next >= 100) {
            if (max <= 100) {
                Abilities.tell(player, "\u00a7b\u26a1\u00a7l Fully charged! \u00a7eRight-click to fire!");
            } else {
                Abilities.tell(player, "\u00a7c\u00a7l\u26a1 WARNING: DO NOT RELEASE BEAM UNTIL 200% "
                        + "(Inflicts progressive self-damage)!");
                Fx.soundTo(player, "entity.lightning_bolt.thunder", 0.7, 2.0);
            }
        }
        ServerLevel level = Fx.level(player);
        Fx.particles(level, Fx.dust(CYAN, 1.0), player.position().add(0, 1, 0), 10, 0.4, 0.4, 0.4, 0);
        Fx.particles(level, "electric_spark", player.position().add(0, 0.8, 0), 4, 0.3, 0.3, 0.3, 0.05);

        int filled = (int) Math.min(20, next / 100 * 20);
        String bar = "\u2588".repeat(filled) + "\u00a78" + "\u2588".repeat(20 - filled);
        Hud.send(player, String.format(Locale.ROOT,
                "\u00a7b\u26a1 Flux Beam: \u00a7e%s \u00a7b%.1f%% \u00a77| \u00a7f%,.0fW", bar, next, left));
    }

    // ---- beam ----

    private static void beam(ServerPlayer player) {
        if (!Abilities.canUse(player, "flux-beam")) {
            return;
        }
        double charge = charge(player);
        int minimum = Config.getInt("abilities.flux-beam.min-charge", 10);
        if (charge >= minimum) {
            fire(player, charge);
        } else if (CHARGING.contains(player.getUUID())) {
            Abilities.tell(player, String.format(Locale.ROOT,
                    "\u00a7b\u26a1 \u00a7oCharging Flux Beam in progress... (%.1f%% / %d%% min to fire)", charge, minimum));
        } else if (watts(player) <= 0) {
            Abilities.tell(player, "\u00a7c\u00a7lYour Flux Gem has 0 Watts! \u00a77Use \u00a7f/bliss charge \u00a77to "
                    + "open the charging station and insert conductive fuels.");
        } else {
            CHARGING.add(player.getUUID());
            TICKS.put(player.getUUID(), 0);
            Abilities.tell(player, "\u00a7b\u26a1 \u00a7oCharging Flux Beam from battery... "
                    + "Right-click again once charged (min " + minimum + "%) to fire!");
            Fx.soundTo(player, "block.beacon.ambient", 0.7, 1.5);
        }
    }

    private static void fire(ServerPlayer player, double charge) {
        LivingEntity target = Fx.lookingAt(player, Config.getDouble("abilities.flux-beam.range", 30), 0.3, entity -> true);
        if (target == null) {
            Abilities.tell(player, "\u00a7cNo target found!");
            return;
        }
        boolean trusted = Fx.trusted(player, target);
        if (!trusted && target instanceof ServerPlayer other && (other.isCreative() || other.isSpectator())) {
            Abilities.tell(player, "\u00a7cCannot hit players in creative/spectator mode!");
            return;
        }
        number(player, "flux-charge", 0);
        CHARGING.remove(player.getUUID());
        if (charge >= 100) {
            Progress.unlock(player, Achievement.OVERCHARGED);
        }
        if (charge >= 200) {
            Fx.sound(player, "entity.warden.sonic_charge", 1.5, 1.0);
            Fx.sound(player, "entity.warden.sonic_boom", 1.5, 0.8);
        }
        ServerLevel level = Fx.level(player);
        double maxArmor = Config.getDouble("abilities.damage.flux-beam-max-armor-damage", 250);
        int armorDamage = (int) (charge / 100 * maxArmor);
        String name = target.getName().getString();

        if (trusted) {
            int restored = 0;
            for (EquipmentSlot slot : ARMOR) {
                ItemStack piece = target.getItemBySlot(slot);
                if (piece.isDamageableItem() && piece.getDamageValue() > 0) {
                    int amount = Math.min(piece.getDamageValue(), armorDamage);
                    piece.setDamageValue(piece.getDamageValue() - amount);
                    restored += amount;
                }
            }
            beamParticles(level, player.getEyePosition(), target.getEyePosition().add(0, 1, 0));
            Fx.particles(level, "happy_villager", target.position().add(0, 1, 0), 50, 0.5, 1.0, 0.5, 0);
            Fx.sound(target, "block.anvil.use", 0.5, 2.0);
            Abilities.tell(player, "\u00a7a\u00a7lRestored " + name + "'s armor! (+" + restored + " durability)");
            return;
        }

        double base = Config.getDouble("abilities.damage.flux-beam-base", 12.5);
        double damage = base * (1 + charge / 50);
        beamParticles(level, player.getEyePosition(), target.getEyePosition().add(0, 1, 0));
        Fx.trueDamage(target, player, damage);
        for (EquipmentSlot slot : ARMOR) {
            ItemStack piece = target.getItemBySlot(slot);
            if (!piece.isDamageableItem()) {
                continue;
            }
            int value = piece.getDamageValue() + armorDamage;
            if (value >= piece.getMaxDamage()) {
                piece.shrink(1);
                Fx.sound(target, "entity.item.break", 1.0, 1.0);
            } else {
                piece.setDamageValue(value);
            }
        }
        if (target instanceof ServerPlayer victim) {
            victim.connection.send(new ClientboundSetTitlesAnimationPacket(5, 15, 10));
            victim.connection.send(new ClientboundSetSubtitleTextPacket(Text.legacy(
                    String.format(Locale.ROOT, "\u00a7c\u00a7l-%.1f HP", damage), null)));
            victim.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
            Hud.send(victim, String.format(Locale.ROOT,
                    "\u00a7c\u00a7l\u26a1 FLUX BEAM HIT! -%.1f HP \u00a77(Armor: -%d)", damage, armorDamage));
        }
        impact(level, target.position());
        Fx.soundTo(player, "entity.lightning_bolt.thunder", 1.5, 1.8);
        Fx.sound(target, "entity.lightning_bolt.impact", 1.5, 1.5);
        Fx.sound(target, "entity.generic.explode", 0.8, 1.5);
        Fx.sound(target, "entity.player.hurt", 1.0, 0.8);
        Abilities.used(player, "flux-beam");
        Abilities.tell(player, String.format(Locale.ROOT,
                "\u00a7b\u26a1\u00a7l FLUX BEAM HIT! \u00a7r\u00a7o%s \u00a77(%.0f%% charge)", name, charge));
        Abilities.tell(player, String.format(Locale.ROOT,
                "\u00a7c  \u2764 Damage: %.1f HP \u00a78| \u00a77Armor: -%d", damage, armorDamage));
    }

    private static void beamParticles(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 line = to.subtract(from);
        int points = (int) (line.length() * 8);
        if (points == 0) {
            return;
        }
        Vec3 forward = line.normalize();
        Vec3 side = Math.abs(forward.y) > 0.99 ? new Vec3(1, 0, 0) : forward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = forward.cross(side).normalize();
        DustParticleOptions thick = Fx.dust(CYAN, 1.2);
        DustParticleOptions thin = Fx.dust(CYAN, 0.8);
        for (int i = 0; i <= points; i++) {
            Vec3 at = from.add(line.scale((double) i / points));
            Fx.particles(level, "electric_spark", at, 8, 0.08, 0.08, 0.08, 0.03);
            Fx.particles(level, thick, at, 6, 0.1, 0.1, 0.1, 0);
            Fx.particles(level, thin, at, 4, 0.15, 0.15, 0.15, 0);
            Fx.particles(level, "end_rod", at, 3, 0.05, 0.05, 0.05, 0);
            Fx.particles(level, "soul_fire_flame", at, 2, 0.05, 0.05, 0.05, 0);
            if (i % 3 == 0) {
                for (int arm = 0; arm < 3; arm++) {
                    double angle = i * 0.3 + arm * Math.PI * 2 / 3;
                    Vec3 offset = side.scale(Math.cos(angle) * 0.25).add(up.scale(Math.sin(angle) * 0.25));
                    Fx.particles(level, "electric_spark", at.add(offset), 1, 0, 0, 0, 0);
                }
            }
        }
    }

    private static void impact(ServerLevel level, Vec3 feet) {
        Vec3 at = feet.add(0, 1, 0);
        Fx.particles(level, Fx.dust(CYAN, 1.3), at, 150, 1.2, 1.5, 1.2, 0);
        Fx.particles(level, Fx.dust(0xFF3232, 1.5), at, 100, 1.0, 1.0, 1.0, 0);
        Fx.particles(level, "electric_spark", at, 200, 0.8, 1.0, 0.8, 0.15);
        Fx.particles(level, "crit", at, 80, 0.6, 0.8, 0.6, 0.3);
        Fx.particles(level, "enchanted_hit", at, 100, 0.8, 1.0, 0.8, 0.2);
        Fx.particles(level, "soul_fire_flame", at, 60, 0.6, 0.8, 0.6, 0.08);
        Fx.particles(level, "explosion", at, 5, 0.5, 0.5, 0.5, 0);
        Fx.ring(level, Fx.dust(0xFF3232, 1.5), feet, 1.5, 32, 0.5, 5);
        Fx.ring(level, Fx.particle("electric_spark"), feet, 1.5, 32, 0.5, 3);
    }

    // ---- tier 2 ----

    private static void ground(ServerPlayer player) {
        if (!Abilities.canUse(player, "flux-ground")) {
            return;
        }
        LivingEntity target = Fx.lookingAt(player, Config.getDouble("abilities.flux-ground.range", 20), 0.3, entity -> true);
        if (target == null) {
            Abilities.tell(player, "\u00a7cNo target found!");
            return;
        }
        String name = target.getName().getString();
        if (Fx.trusted(player, target)) {
            Abilities.tell(player, "\u00a7c\u00a7lYou cannot stun " + name + " because they are trusted!");
            return;
        }
        int seconds = Config.getInt("abilities.durations.flux-ground-freeze", 5);
        Fx.effectLevel(target, "slowness", seconds * 20, "abilities.flux-ground.slowness-level", 4,
                false, true);
        Fx.effectLevel(target, "mining_fatigue", seconds * 20, "abilities.flux-ground.mining-fatigue-level", 2,
                false, true);
        Fx.effectLevel(target, "weakness", seconds * 20, "abilities.flux-ground.weakness-level", 1,
                false, true);
        target.setInvulnerableTime(0);
        ServerLevel level = Fx.level(target);
        Stun.ground(target, seconds);
        if (target instanceof ServerPlayer victim) {
            int[] swaps = {0};
            Scheduler.every(10, () -> {
                if (!victim.isAlive() || victim.hasDisconnected() || !Stun.immobile(victim)) {
                    return false;
                }
                // The first run is immediate; the plugin waits half a second before scrambling.
                if (swaps[0]++ > 0) {
                    Inventory inventory = victim.getInventory();
                    int a = ThreadLocalRandom.current().nextInt(9);
                    int b = ThreadLocalRandom.current().nextInt(9);
                    ItemStack first = inventory.getItem(a);
                    inventory.setItem(a, inventory.getItem(b));
                    inventory.setItem(b, first);
                }
                return swaps[0] <= seconds * 2;
            });
            Abilities.tell(victim, "\u00a7c\u00a7lYou have been grounded for " + seconds
                    + " seconds! You cannot move or jump!");
        }
        Vec3 at = target.position();
        Fx.particles(level, Fx.dust(DARK_CYAN, 1.5), at.add(0, 1, 0), 200, 1.0, 1.8, 1.0, 0);
        Fx.particles(level, "electric_spark", at.add(0, 1, 0), 100, 0.8, 1.2, 0.8, 0.1);
        Fx.particles(level, "enchanted_hit", at.add(0, 1, 0), 60, 0.6, 1.0, 0.6, 0.1);
        Fx.particles(level, "smoke", at.add(0, 1, 0), 40, 0.5, 0.8, 0.5, 0.02);
        Fx.ring(level, Fx.dust(DARK_CYAN, 1.5), at, 1.8, 24, 0.1, 8);
        Fx.ring(level, Fx.particle("electric_spark"), at, 1.8, 24, 0.5, 3);
        Fx.sound(target, "block.glass.break", 1.0, 0.5);
        Fx.sound(target, "entity.lightning_bolt.thunder", 0.8, 1.5);
        Fx.sound(player, "entity.lightning_bolt.impact", 1.0, 1.2);
        Fx.particles(Fx.level(player), "electric_spark", player.position().add(0, 1, 0), 50, 0.5, 0.8, 0.5, 0.1);
        Abilities.usedFor(player, "flux-ground", seconds);
        Abilities.announce(player, "Ground");
        Abilities.tell(player, "\u00a7b\u26a1 \u00a7oGrounded " + name + " for " + seconds + " seconds!");
    }

    private static void flashbang(ServerPlayer player) {
        if (!Abilities.canUse(player, "flux-flashbang")) {
            return;
        }
        double radius = Config.getDouble("abilities.flux-flashbang.radius", 8.0);
        int seconds = Config.getInt("abilities.durations.flux-flashbang", 5);
        ServerLevel level = Fx.level(player);
        int hit = 0;
        for (LivingEntity entity : Fx.enemies(player, player.position(), radius)) {
            Fx.effectLevel(entity, "blindness", seconds * 20, "abilities.flux-flashbang.blindness-level", 1,
                    false, true);
            Fx.effectLevel(entity, "nausea", seconds * 20, "abilities.flux-flashbang.nausea-level", 2,
                    false, true);
            Fx.particles(level, Fx.dust(0xFFFFFF, 1.5), entity.position().add(0, 1, 0), 80, 0.5, 0.8, 0.5, 0);
            if (entity instanceof ServerPlayer victim) {
                Abilities.tell(victim, "\u00a7f\u00a7lFLASHBANGED! \u00a77You are blinded!");
            }
            hit++;
        }
        Vec3 center = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(0xFFFFFF, 2.0), center, 200, radius / 2, radius / 2, radius / 2, 0);
        Fx.particles(level, "firework", center, 50, radius / 3, radius / 3, radius / 3, 0.2);
        Fx.particles(level, "electric_spark", center, 80, radius / 2, radius / 2, radius / 2, 0.1);
        Fx.sound(player, "entity.generic.explode", 1.5, 1.8);
        Fx.sound(player, "entity.lightning_bolt.thunder", 1.0, 2.0);
        Abilities.usedFor(player, "flux-flashbang", seconds);
        Abilities.announce(player, "Flashbang");
        Abilities.tell(player, "\u00a7b\u26a1 \u00a7oFlashbang! Blinded " + hit + " enemies!");
    }

    private static void kineticBurst(ServerPlayer player) {
        if (!Abilities.canUse(player, "flux-kinetic-burst")) {
            return;
        }
        double radius = Config.getDouble("abilities.flux-kinetic-burst.radius", 6.0);
        double knockback = Config.getDouble("abilities.flux-kinetic-burst.knockback", 2.5);
        ServerLevel level = Fx.level(player);
        Vec3 origin = player.position();
        int hit = 0;
        for (Entity entity : level.getEntities(player, Fx.box(origin, radius))) {
            if (Fx.trusted(player, entity) || entity.isSpectator()) {
                continue;
            }
            Vec3 away = entity.position().subtract(origin);
            away = away.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 0) : away.normalize();
            Fx.velocity(entity, new Vec3(away.x, Config.getDouble("abilities.flux-kinetic-burst.lift", 0.5), away.z).scale(knockback));
            hit++;
        }
        Fx.particles(level, "sonic_boom", origin.add(0, 1, 0), 10, 1.0, 0.5, 1.0, 0);
        Fx.particles(level, Fx.dust(CYAN, 1.5), origin.add(0, 1, 0), 150, radius / 2, 0.5, radius / 2, 0);
        Fx.particles(level, "electric_spark", origin.add(0, 1, 0), 100, radius / 2, 0.5, radius / 2, 0.2);
        for (double scale : new double[] {0.33, 0.66, 1.0}) {
            Fx.ring(level, Fx.dust(CYAN, 1.5), origin, radius * scale, 32, 0.1, 1);
        }
        Fx.sound(player, "entity.warden.sonic_boom", 1.5, 0.8);
        Fx.sound(player, "entity.generic.explode", 1.2, 0.5);
        Abilities.usedFor(player, "flux-kinetic-burst",
                Config.getInt("abilities.durations.flux-kinetic-burst", 5));
        Abilities.announce(player, "Kinetic Burst");
        Abilities.tell(player, "\u00a7b\u26a1 \u00a7oKinetic Burst! Knocked back " + hit + " entities!");
    }

    // ---- conduction ----

    void conduction(ServerPlayer player) {
        if (!has(player)) {
            Abilities.tell(player, "\u00a7cYou need a Flux Gem!");
            return;
        }
        if (!Abilities.canUse(player, "flux-conduction")) {
            return;
        }
        int range = Config.getInt("abilities.flux-conduction.range", 10);
        ServerLevel level = Fx.level(player);
        BlockPos origin = player.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-range, -range, -range),
                origin.offset(range, range, range))) {
            double distance = pos.distSqr(origin);
            if (distance >= bestDistance) {
                continue;
            }
            String name = Fx.blockName(level, pos);
            if (name.contains("copper") && !name.endsWith("_ore") && !name.startsWith("raw_")) {
                best = pos.immutable();
                bestDistance = distance;
            }
        }
        if (best == null) {
            Abilities.tell(player, "\u00a7c\u26a1 \u00a7oNo copper blocks within " + range + " blocks!");
            return;
        }
        if (!passable(level, best.above()) || !passable(level, best.above(2))) {
            Abilities.tell(player, "\u00a7c\u26a1 \u00a7oThere is no safe space above that copper block!");
            return;
        }
        Vec3 from = player.position();
        Vec3 to = new Vec3(best.getX() + 0.5, best.getY() + 1, best.getZ() + 0.5);
        Progress.progress(player, Achievement.ZIP_AWAY,
                Progress.progress(player, Achievement.ZIP_AWAY) + (int) Math.round(from.distanceTo(to)));
        Fx.particles(level, "electric_spark", from.add(0, 1, 0), 50, 0.4, 0.6, 0.4, 0.1);
        Fx.particles(level, Fx.dust(CYAN, 1.2), from.add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0);
        Fx.sound(level, from, "entity.enderman.teleport", 1.0, 1.5);
        Fx.teleport(player, level, to);
        Fx.particles(level, "electric_spark", to.add(0, 0.5, 0), 50, 0.4, 0.6, 0.4, 0.1);
        Fx.particles(level, Fx.dust(CYAN, 1.2), to.add(0, 0.5, 0), 40, 0.4, 0.6, 0.4, 0);
        Fx.sound(level, to, "block.copper_bulb.turn_on", 1.0, 1.2);
        Abilities.tell(player, "\u00a7b\u26a1 \u00a7oConducted to copper!");
        Abilities.used(player, "flux-conduction");
    }

    private static boolean passable(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    // ---- passives ----

    @Override
    void passive(ServerPlayer player, int tier) {
        for (String name : new String[] {"weakness", "slowness", "hunger"}) {
            BuiltInRegistries.MOB_EFFECT.get(Identifier.withDefaultNamespace(name))
                    .ifPresent(player::removeEffect);
        }
    }

    // ---- flow state ----

    private static final class Flow {
        int level;
        long last;
        long raised;
    }

    /** Players who were standing on something last tick, to spot jumps. */
    private static final Set<UUID> GROUNDED = new HashSet<>();

    private static int flowSetting(String key, int fallback) {
        return Config.getInt("passives.flux.flow." + key, fallback);
    }

    /** Mining and shooting keep the flow going. Sprinting, jumping and hitting are reported elsewhere. */
    void register() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer serverPlayer && active(serverPlayer)) {
                flow(serverPlayer);
            }
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Projectile projectile && entity.tickCount == 0
                    && projectile.getOwner() instanceof ServerPlayer shooter
                    && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath().endsWith("arrow")
                    && active(shooter)) {
                flow(shooter);
            }
        });
    }

    private void moving(ServerPlayer player) {
        UUID id = player.getUUID();
        boolean grounded = player.onGround();
        boolean jumped = !grounded && GROUNDED.contains(id) && player.getY() > player.yOld;
        if (grounded) {
            GROUNDED.add(id);
        } else {
            GROUNDED.remove(id);
        }
        if ((player.isSprinting() || jumped) && active(player)) {
            flow(player);
        }
    }

    /**
     * Flow State: moving, mining and fighting build stacks, at most one per stack interval. They last as long
     * as the player keeps going, and each stack level has its own speed and haste.
     */
    private void flow(ServerPlayer player) {
        long now = player.level().getGameTime();
        int window = Math.max(1, flowSetting("window-seconds", 3)) * 20;
        int max = Math.max(1, flowSetting("max-stacks", 5));
        Flow flow = FLOW.computeIfAbsent(player.getUUID(), unused -> new Flow());
        if (flow.level == 0 || now - flow.last > window || now < flow.last) {
            flow.level = 1;
            flow.raised = now;
        }
        flow.last = now;
        boolean rose = false;
        if (flow.level < max && now - flow.raised >= flowSetting("ticks-per-stack", 40)) {
            flow.level++;
            flow.raised = now;
            rose = true;
        }
        int speed = step("speed-levels", flow.level);
        if (speed > 0) {
            Fx.effect(player, "speed", window, speed - 1, true, false);
        }
        int haste = step("haste-levels", flow.level);
        if (haste > 0) {
            Fx.effect(player, "haste", window, haste - 1, true, false);
        }
        if (!rose) {
            return;
        }
        Fx.particles(Fx.level(player), "electric_spark", player.position().add(0, 1, 0), 10 + flow.level * 2,
                0.3, 0.5, 0.3, 0.05);
        if (flow.level == max) {
            Fx.soundTo(player, "block.beacon.power_select", 1.0, 2.0);
            Abilities.tell(player, "\u00a7b\u00a7l\u26a1 MAX FLOW STATE!");
        } else {
            Fx.soundTo(player, "block.note_block.pling", 0.4, 0.8 + flow.level * 0.2);
        }
    }

    /** The potion level for this many stacks. The last entry covers any stacks past the end of the list. */
    private static int step(String key, int stacks) {
        List<String> levels = Config.getList("passives.flux.flow." + key);
        if (levels.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(levels.get(Math.min(stacks, levels.size()) - 1).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    void onHit(ServerPlayer attacker, LivingEntity victim) {
        if (active(attacker)) {
            flow(attacker);
        }
    }

    /** Shocking arrows: with Flux in either hand, most arrow hits ground the target. */
    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        Entity arrow = source.getDirectEntity();
        // Release Static Burst on a real swing that can land, not on ability damage or a hit in immunity frames.
        if (arrow == attacker && !Fx.abilityDamage && ((EntityAccessor) victim).blissgems$invulnerableTime() <= 10
                && !ABSORBING.contains(attacker.getUUID())) {
            Double stored = STORED.remove(attacker.getUUID());
            if (stored != null) {
                Vec3 at = victim.position().add(0, 1, 0);
                Fx.particles(Fx.level(victim), "electric_spark", at, 80, 0.6, 0.8, 0.6, 0.2);
                Fx.sound(victim, "entity.lightning_bolt.impact", 1.0, 1.6);
                amount += stored.floatValue();
            }
        }
        if (arrow == null || arrow == attacker
                || !BuiltInRegistries.ENTITY_TYPE.getKey(arrow.getType()).getPath().endsWith("arrow")) {
            return amount;
        }
        if (!active(attacker) || victim == attacker || Fx.trusted(attacker, victim) || victim.isBlocking()
                || ThreadLocalRandom.current().nextDouble()
                        >= Config.getDouble("passives.flux.arrow-ground-chance", 0.6)) {
            return amount;
        }
        int tier = tier(attacker);
        int seconds = Config.getInt("abilities.durations.flux-arrow-ground", 3);
        Stun.ground(victim, seconds);
        Abilities.tell(attacker, "\u00a7b\u00a7oShocking Arrow hit! Grounded for " + seconds + "s.");
        if (victim instanceof ServerPlayer hit) {
            Abilities.tell(hit, "\u00a7c\u00a7lYou have been grounded for " + seconds + " seconds!");
        }
        ServerLevel level = Fx.level(victim);
        Vec3 at = victim.position().add(0, 1, 0);
        Fx.particles(level, "electric_spark", at, 60, 0.7, 0.7, 0.7, 0.1);
        Fx.particles(level, "enchanted_hit", at, 30, 0.5, 0.5, 0.5, 0.1);
        Fx.particles(level, "crit", at, 20, 0.5, 0.5, 0.5, 0.1);
        return amount + (float) Config.getDouble("passives.flux.tier" + tier + ".shocking-arrow-damage",
                tier == 2 ? 3.0 : 2.0);
    }

    @Override
    float incoming(ServerPlayer victim, DamageSource source, float amount) {
        UUID id = victim.getUUID();
        if (ABSORBING.contains(id) && source.getEntity() != null && source.getEntity() != victim
                && ((EntityAccessor) victim).blissgems$invulnerableTime() <= 10) {
            double cap = Config.getDouble("abilities.flux-static-burst.max-bonus", 20.0);
            STORED.put(id, Math.min(cap, STORED.getOrDefault(id, 0.0) + amount));
        }
        if (!(source.getDirectEntity() instanceof Creeper creeper) || !creeper.isPowered() || !active(victim)) {
            return amount;
        }
        double reduction = Config.getDouble("passives.flux.charged-creeper-reduction", 1.0);
        Vec3 at = victim.position().add(0, 1, 0);
        Fx.particles(Fx.level(victim), Fx.dust(CYAN, 1.2), at, 50, 0.5, 0.5, 0.5, 0);
        Fx.particles(Fx.level(victim), "electric_spark", at, 30, 0.5, 0.5, 0.5, 0.1);
        Abilities.tell(victim, "\u00a7b\u26a1 \u00a7oFlux gem absorbed the charged creeper blast!");
        return (float) (amount * (1 - reduction));
    }

    @Override
    void leave(ServerPlayer player) {
        CHARGING.remove(player.getUUID());
        TICKS.remove(player.getUUID());
        FLOW.remove(player.getUUID());
        GROUNDED.remove(player.getUUID());
        ABSORBING.remove(player.getUUID());
        STORED.remove(player.getUUID());
    }

    @Override
    void stop(net.minecraft.server.MinecraftServer server) {
        CHARGING.clear();
        TICKS.clear();
        FLOW.clear();
        GROUNDED.clear();
        ABSORBING.clear();
        STORED.clear();
    }

    // ---- charging station ----

    void station(ServerPlayer player) {
        if (!has(player)) {
            Abilities.tell(player, "\u00a7cYou need a Flux Gem!");
            return;
        }
        SimpleContainer contents = new SimpleContainer(27);
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, viewer) -> new Station(id, inventory, contents, player),
                Component.literal("\u00a7b\ud83d\udd2e Flux Charging Station")));
        Fx.soundTo(player, "block.chest.open", 0.8, 1.5);
    }

    private static final int[] FUEL_SLOTS = {10, 11, 12, 14, 15, 16};

    private static boolean fuelSlot(int slot) {
        for (int fuel : FUEL_SLOTS) {
            if (fuel == slot) {
                return true;
            }
        }
        return false;
    }

    private static double fuelValue(ItemStack stack) {
        if (stack.isEmpty() || GemItems.idOf(stack) != null && !GemItems.idOf(stack).isEmpty()) {
            return 0;
        }
        String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        double fallback = switch (name) {
            case "copper_ingot" -> 1928;
            case "copper_block" -> 17352;
            case "iron_ingot" -> 106;
            case "iron_block" -> 1067;
            case "diamond" -> 5202;
            case "diamond_block", "netherite_ingot" -> 46819;
            case "netherite_block" -> 421378;
            case "wither_skeleton_skull" -> 112047;
            default -> 0;
        };
        double value = Config.getDouble("abilities.flux-charging.fuel-values." + name.toUpperCase(Locale.ROOT),
                fallback);
        return Config.getDouble("abilities.flux-charging.fuels." + name.replace('_', '-'), value);
    }

    private static final class Station extends ChestMenu {
        private final SimpleContainer contents;
        private final ServerPlayer owner;

        private Station(int id, Inventory inventory, SimpleContainer contents, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, id, inventory, contents, 3);
            this.contents = contents;
            this.owner = owner;
            draw();
        }

        private void draw() {
            double watts = watts(owner);
            double beam = charge(owner);
            boolean charging = CHARGING.contains(owner.getUUID());
            for (int slot = 0; slot < 27; slot++) {
                if (!fuelSlot(slot)) {
                    contents.setItem(slot, Menu.icon("black_stained_glass_pane", " "));
                }
            }
            String max = String.format(Locale.ROOT, "%,.0f", maxWatts());
            contents.setItem(4, Menu.icon("nether_star", "\u00a76\u00a7l\u26a1 Current Status", "",
                    String.format(Locale.ROOT, "\u00a7fTotal Watts: \u00a7b%,.0f \u00a77/ \u00a7b%s", watts, max),
                    String.format(Locale.ROOT, "\u00a7fBattery Charge: \u00a7a%.2f%%", watts / maxWatts() * 100),
                    String.format(Locale.ROOT, "\u00a7fBeam Ready: \u00a7e%.2f%%", beam), "",
                    charging ? "\u00a7aCurrently Charging" : "\u00a7cNot Charging"));
            contents.setItem(22, Menu.icon("lever",
                    charging ? "\u00a7c\u00a7lStop Charging" : "\u00a7a\u00a7lStart Charging"));
            List<String> lore = new ArrayList<>();
            lore.add("\u00a77Put fuel in the empty slots:");
            for (String fuel : new String[] {"copper_ingot", "copper_block", "iron_ingot", "iron_block", "diamond",
                    "diamond_block", "netherite_ingot", "netherite_block", "wither_skeleton_skull"}) {
                ItemStack stack = new ItemStack(
                        BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(fuel)));
                lore.add(String.format(Locale.ROOT, "\u00a7f%s: \u00a7b%,.0fW",
                        fuel.replace('_', ' '), fuelValue(stack)));
            }
            lore.add("\u00a77Max capacity: \u00a7b" + max + "W");
            contents.setItem(26, Menu.icon("book", "\u00a7b\u00a7lHow to Charge", lore.toArray(String[]::new)));
        }

        @Override
        public void clicked(int slot, int button, ContainerInput input, Player player) {
            if (input == ContainerInput.PICKUP_ALL || slot >= 0 && slot < 27 && !fuelSlot(slot)) {
                sendAllDataToRemote();
                if (slot == 22 && input == ContainerInput.PICKUP) {
                    setCharging(owner, !CHARGING.contains(owner.getUUID()));
                    draw();
                }
                return;
            }
            if (fuelSlot(slot) && !getCarried().isEmpty() && fuelValue(getCarried()) <= 0) {
                Abilities.tell(owner, "\u00a7cThis item is not a conductive fuel!");
                sendAllDataToRemote();
                return;
            }
            super.clicked(slot, button, input, player);
            Scheduler.later(1, this::consume);
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            if (index < 27 || fuelValue(getSlot(index).getItem()) <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = getSlot(index).getItem();
            for (int fuel : FUEL_SLOTS) {
                if (contents.getItem(fuel).isEmpty()) {
                    contents.setItem(fuel, stack.copy());
                    getSlot(index).set(ItemStack.EMPTY);
                    break;
                }
            }
            return ItemStack.EMPTY;
        }

        /** Burns only as many items as still fit in the battery. */
        private void consume() {
            if (owner.containerMenu != this) {
                return;
            }
            double watts = watts(owner);
            boolean burned = false;
            for (int slot : FUEL_SLOTS) {
                ItemStack stack = contents.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                double value = fuelValue(stack);
                if (value <= 0) {
                    contents.setItem(slot, ItemStack.EMPTY);
                    Items.give(owner, stack);
                    continue;
                }
                int used = (int) Math.min(stack.getCount(), Math.ceil((maxWatts() - watts) / value));
                if (used > 0) {
                    watts = Math.min(maxWatts(), watts + used * value);
                    stack.shrink(used);
                    burned = true;
                }
            }
            if (burned) {
                setWatts(owner, watts);
                Abilities.tell(owner, String.format(Locale.ROOT,
                        "\u00a7b\ud83d\udd2e \u00a7bYou now have \u00a7f%,.0f \u00a7bwatts, up to \u00a7a%.2f%% "
                                + "\u00a7bcharge.", watts, watts / maxWatts() * 100));
                Fx.soundTo(owner, "block.amethyst_block.chime", 1.0, 1.4);
            }
            draw();
            sendAllDataToRemote();
        }

        @Override
        public void removed(Player player) {
            for (int slot : FUEL_SLOTS) {
                ItemStack stack = contents.removeItemNoUpdate(slot);
                if (!stack.isEmpty()) {
                    Items.give(owner, stack);
                }
            }
            super.removed(player);
        }
    }
}
