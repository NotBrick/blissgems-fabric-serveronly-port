package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Speed: blur strikes, speed storm, terminal velocity, gale clouds and the lightning backstab. */
final class SpeedGem extends Gem {
    private static final int YELLOW = 0xFFFF00;

    private static final class Charges {
        int left;
        Scheduler.Task expiry;

        Charges(int left) {
            this.left = left;
        }
    }

    private static final Map<UUID, Charges> BLUR = new HashMap<>();
    private static final Map<UUID, Charges> GALE = new HashMap<>();
    private static final Map<UUID, Scheduler.Task> STORMS = new HashMap<>();

    SpeedGem() {
        super("speed");
    }

    int blurCharges(ServerPlayer player) {
        Charges charges = BLUR.get(player.getUUID());
        return charges == null ? 0 : charges.left;
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        switch (slot) {
            case PRIMARY -> {
                if (tier == 2 && player.isShiftKeyDown()) {
                    storm(player);
                } else {
                    blur(player);
                }
            }
            case SECONDARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    storm(player);
                }
            }
            case TERTIARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    terminalVelocity(player);
                }
            }
            case QUATERNARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    galeClouds(player);
                }
            }
            case QUINARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    backstab(player);
                }
            }
            default -> {
            }
        }
    }

    // ---- blur ----

    private void blur(ServerPlayer player) {
        UUID id = player.getUUID();
        if (BLUR.containsKey(id)) {
            strike(player);
            return;
        }
        if (!Abilities.canUse(player, "speed-blur")) {
            return;
        }
        int strikes = Config.getInt("abilities.blur.strikes", 5);
        int timeout = Config.getInt("abilities.blur.charge-timeout-seconds", 30);
        Charges charges = new Charges(strikes);
        BLUR.put(id, charges);
        Fx.soundTo(player, "entity.breeze.shoot", 1.0, 2.0);
        Fx.soundTo(player, "block.beacon.activate", 1.0, 1.8);
        ServerLevel level = Fx.level(player);
        Vec3 at = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(YELLOW, 2.0), at, 150, 0.8, 0.8, 0.8, 0);
        Fx.particles(level, "electric_spark", at, 80, 0.8, 0.8, 0.8, 0);
        Fx.particles(level, "gust", at.add(0, 3, 0), 40, 0.5, 0.5, 0.5, 0);
        charges.expiry = Scheduler.later(timeout * 20, () -> {
            BLUR.remove(id);
            Abilities.end(player, "speed-blur");
        });
        Abilities.usedFor(player, "speed-blur", timeout);
        Abilities.announce(player, "Blur");
    }

    private void strike(ServerPlayer player) {
        UUID id = player.getUUID();
        Charges charges = BLUR.get(id);
        ServerLevel level = Fx.level(player);
        double damage = Config.getDouble("abilities.damage.blur", 4.0);
        double knockback = Config.getDouble("abilities.blur.knockback", 1.5);
        double range = Config.getDouble("abilities.blur.range", 20);
        BlockHitResult hit = Fx.lookingAtBlock(player, range);
        Vec3 target = hit == null ? player.getEyePosition().add(player.getLookAngle().scale(range))
                : new Vec3(hit.getBlockPos().getX() + 0.5, hit.getBlockPos().getY() + 1,
                        hit.getBlockPos().getZ() + 0.5);
        DustParticleOptions dust = Fx.dust(YELLOW, 2.5);
        lightning(level, target);
        Fx.particles(level, dust, target, 250, 1.5, 2.0, 1.5, 0);
        Fx.particles(level, "electric_spark", target, 150, 1.2, 1.5, 1.2, 0.1);
        Fx.particles(level, "explosion", target.add(0, 3, 0), 8, 1.0, 0.5, 1.0, 0);
        Fx.particles(level, "gust", target.add(0, 3, 0), 60, 1.0, 0.5, 1.0, 0);
        Fx.ring(level, dust, target, 3.0, 32, 0.2, 8);
        Fx.sound(level, target, "entity.lightning_bolt.thunder", 1.5, 1.0);
        Fx.sound(level, target, "entity.generic.explode", 0.8, 1.2);
        Scheduler.later(5, () -> {
            Fx.sound(level, target, "entity.player.attack.sweep", 1.2, 1.4);
            Fx.particles(level, "sweep_attack", target.add(0, 1, 0), 3, 0.6, 0.3, 0.6, 0);
            for (LivingEntity victim : Fx.enemies(player, target, Config.getDouble("abilities.blur.hit-radius", 3.5))) {
                Fx.damage(victim, player, damage);
                Scheduler.later(1, () -> {
                    if (victim.isAlive()) {
                        Vec3 away = victim.position().subtract(target);
                        away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
                        Fx.velocity(victim, new Vec3(away.x * knockback, 0.5, away.z * knockback));
                    }
                });
                Vec3 body = victim.position().add(0, 1, 0);
                Fx.particles(level, dust, body, 40, 0.5, 0.5, 0.5, 0);
                Fx.particles(level, "electric_spark", body, 25, 0.5, 0.5, 0.5, 0);
            }
        });
        Scheduler.later(20, () -> {
            Fx.particles(level, dust, target.add(0, 1, 0), 60, 0.4, 0.9, 0.4, 0);
            Fx.particles(level, "electric_spark", target.add(0, 1, 0), 40, 0.4, 0.9, 0.4, 0.05);
        });
        if (--charges.left <= 0) {
            BLUR.remove(id);
            charges.expiry.cancel();
            Abilities.end(player, "speed-blur");
        }
    }

    /** A lightning bolt drawn with particles, so it cannot set fires or hurt anyone. */
    private static void lightning(ServerLevel level, Vec3 at) {
        for (double y = 0; y < 10; y += 0.25) {
            double sway = Math.sin(y * 2.7) * 0.25;
            Fx.particles(level, "end_rod", at.add(sway, y, -sway), 2, 0.05, 0.05, 0.05, 0);
            Fx.particles(level, "electric_spark", at.add(sway, y, -sway), 4, 0.1, 0.1, 0.1, 0);
        }
        Fx.sound(level, at, "entity.lightning_bolt.impact", 1.0, 1.0);
    }

    // ---- storm ----

    private void storm(ServerPlayer player) {
        UUID id = player.getUUID();
        if (STORMS.containsKey(id)) {
            endStorm(player);
            return;
        }
        if (!Abilities.canUse(player, "speed-storm")) {
            return;
        }
        int seconds = Config.getInt("abilities.durations.speed-storm", 10);
        double radius = Config.getDouble("abilities.speed-storm.radius", 8.0);
        Fx.soundTo(player, "entity.lightning_bolt.thunder", 1.5, 1.5);
        Fx.soundTo(player, "block.beacon.activate", 1.0, 1.8);
        ServerLevel level = Fx.level(player);
        Vec3 start = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(YELLOW, 2.0), start, 300, 2.0, 2.0, 2.0, 0);
        Fx.particles(level, "electric_spark", start, 200, 2.0, 2.0, 2.0, 0);
        Fx.particles(level, "gust", start, 100, 1.5, 1.5, 1.5, 0);
        Fx.particles(level, "explosion", start, 10, 1.0, 1.0, 1.0, 0);
        int[] elapsed = {0};
        STORMS.put(id, Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || elapsed[0] >= seconds * 20) {
                endStorm(player);
                return false;
            }
            stormTick(player, ++elapsed[0], radius);
            return true;
        }));
        Abilities.usedFor(player, "speed-storm", seconds);
        Abilities.announce(player, "Speed Storm");
        Abilities.tell(player, "\u00a7e\u00a7oSpeed Storm active for " + seconds
                + "s! Allies gain Speed + Haste, enemies freeze!");
    }

    private static void stormTick(ServerPlayer player, int tick, double radius) {
        ServerLevel level = Fx.level(player);
        Vec3 center = player.position();
        if (tick % 20 == 0) {
            int buff = Config.getInt("abilities.speed-storm.ally-buff-duration", 45) * 20;
            int slow = Config.getInt("abilities.speed-storm.enemy-slowness-level", 3);
            for (ServerPlayer target : Fx.players(level, center, radius)) {
                if (target == player || Fx.trusted(player, target)) {
                    Fx.effectLevel(target, "speed", buff, "abilities.speed-storm.ally-speed-level", 3,
                            false, true);
                    Fx.effectLevel(target, "haste", buff, "abilities.speed-storm.ally-haste-level", 2,
                            false, true);
                } else {
                    Fx.effect(target, "slowness", 40, slow, false, true);
                    Fx.effectLevel(target, "weakness", 40, "abilities.speed-storm.enemy-weakness-level", 2,
                            false, true);
                }
            }
        }
        if (tick % 5 == 0) {
            DustParticleOptions dust = Fx.dust(YELLOW, 1.8);
            Fx.ring(level, dust, center, radius, 40, 0.3, 5);
            Fx.ring(level, Fx.particle("electric_spark"), center, radius, 40, 0.5, 2);
            for (int direction = 0; direction < 8; direction++) {
                double angle = direction * Math.PI / 4;
                for (double y = 0; y < 4; y += 0.5) {
                    Fx.particles(level, dust, center.add(Math.cos(angle) * radius, y, Math.sin(angle) * radius),
                            3, 0.1, 0.1, 0.1, 0);
                }
            }
            for (double y = 0; y < 3; y += 0.3) {
                Fx.particles(level, "electric_spark", center.add(0, y, 0), 4, 0.2, 0.1, 0.2, 0.01);
            }
        }
        if (tick % 40 == 0) {
            Fx.sound(level, center, "block.beacon.ambient", 0.6, 1.8);
        }
    }

    private void endStorm(ServerPlayer player) {
        Scheduler.Task task = STORMS.remove(player.getUUID());
        if (task == null) {
            return;
        }
        task.cancel();
        Abilities.end(player, "speed-storm");
        Abilities.tell(player, "\u00a7e\u00a7oSpeed Storm faded.");
        Fx.soundTo(player, "block.beacon.deactivate", 0.6, 1.5);
    }

    // ---- terminal velocity ----

    private static void terminalVelocity(ServerPlayer player) {
        if (!Abilities.canUse(player, "speed-terminal")) {
            return;
        }
        int seconds = Config.getInt("abilities.durations.terminal-velocity", 10);
        Fx.effectLevel(player, "speed", seconds * 20, "abilities.speed-terminal.speed-level", 3, false, true);
        Fx.effectLevel(player, "haste", seconds * 20, "abilities.speed-terminal.haste-level", 5, false, true);
        Fx.soundTo(player, "entity.lightning_bolt.thunder", 1.5, 2.0);
        Fx.soundTo(player, "entity.breeze.shoot", 1.5, 2.0);
        Fx.soundTo(player, "block.beacon.activate", 1.0, 2.0);
        ServerLevel level = Fx.level(player);
        Vec3 at = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(YELLOW, 2.0), at, 300, 1.5, 2.0, 1.5, 0);
        Fx.particles(level, "electric_spark", at, 200, 1.5, 2.0, 1.5, 0);
        Fx.particles(level, "gust", at, 100, 1.0, 1.5, 1.0, 0);
        Fx.particles(level, "explosion", at, 8, 1.0, 1.0, 1.0, 0);
        Fx.particles(level, "happy_villager", at, 60, 1.0, 1.0, 1.0, 0);
        Fx.ring(level, Fx.dust(YELLOW, 2.0), player.position(), 2.5, 32, 0.5, 8);
        Fx.ring(level, Fx.particle("electric_spark"), player.position(), 2.5, 32, 1.0, 4);
        Abilities.usedFor(player, "speed-terminal", seconds);
        Abilities.announce(player, "Terminal Velocity");
        Abilities.tell(player, "\u00a7e\u00a7l\u26a1 TERMINAL VELOCITY \u00a77- Speed " + Config.getInt("abilities.speed-terminal.speed-level", 3)
                + " + Haste " + Config.getInt("abilities.speed-terminal.haste-level", 5) + " for "
                + seconds + " seconds!");
    }

    // ---- gale clouds ----

    private static void galeClouds(ServerPlayer player) {
        UUID id = player.getUUID();
        if (GALE.containsKey(id)) {
            throwCloud(player);
            return;
        }
        if (!Abilities.canUse(player, "speed-gale-clouds")) {
            return;
        }
        Charges charges = new Charges(Config.getInt("abilities.gale-clouds.clouds", 3));
        GALE.put(id, charges);
        charges.expiry = Scheduler.later(Config.getInt("abilities.gale-clouds.charge-timeout-seconds", 20) * 20,
                () -> GALE.remove(id));
        Abilities.used(player, "speed-gale-clouds");
        Fx.soundTo(player, "entity.breeze.inhale", 1.0, 1.4);
        Abilities.announce(player, "Gale Clouds");
        throwCloud(player);
    }

    /** The plugin throws a tagged snowball; this follows the same arc with particles. */
    private static void throwCloud(ServerPlayer player) {
        UUID id = player.getUUID();
        Charges charges = GALE.get(id);
        ServerLevel level = Fx.level(player);
        Vec3[] state = {player.getEyePosition(), player.getLookAngle().scale(1.4)};
        int[] age = {0};
        Scheduler.every(1, () -> {
            Vec3 from = state[0];
            Vec3 to = from.add(state[1]);
            BlockHitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player));
            Vec3 end = block.getType() == HitResult.Type.MISS ? to : block.getLocation();
            Vec3 impact = null;
            for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class,
                    new net.minecraft.world.phys.AABB(from, end).inflate(1),
                    candidate -> candidate != player && candidate.isAlive() && !candidate.isSpectator())) {
                if (entity.getBoundingBox().inflate(0.25).clip(from, end).isPresent()) {
                    impact = entity.position();
                    break;
                }
            }
            if (impact == null && block.getType() != HitResult.Type.MISS) {
                impact = end;
            }
            if (impact != null) {
                cloud(level, impact, player);
                return false;
            }
            Fx.particles(level, "cloud", to, 6, 0.1, 0.1, 0.1, 0.01);
            state[0] = to;
            state[1] = state[1].scale(0.99).add(0, -0.03, 0);
            return ++age[0] < 100;
        });
        Fx.particles(level, "cloud", player.getEyePosition(), 15, 0.2, 0.2, 0.2, 0.02);
        Fx.soundTo(player, "entity.breeze.shoot", 0.9, 1.6);
        if (--charges.left <= 0) {
            GALE.remove(id);
            charges.expiry.cancel();
        } else {
            Abilities.tell(player, "\u00a7e\u00a7oGale Cloud thrown! \u00a77(" + charges.left + " left)");
        }
    }

    private static void cloud(ServerLevel level, Vec3 center, ServerPlayer thrower) {
        double radius = Config.getDouble("abilities.gale-clouds.radius", 3.5);
        int lifetime = Config.getInt("abilities.gale-clouds.duration-seconds", 5) * 20;
        int slowness = Config.getInt("abilities.gale-clouds.slowness-level", 2);
        int slowTicks = Config.getInt("abilities.gale-clouds.slowness-duration-seconds", 4) * 20;
        int lockTicks = Config.getInt("abilities.gale-clouds.wind-charge-cooldown-seconds", 8) * 20;
        Fx.sound(level, center, "entity.breeze.land", 1.0, 1.2);
        int[] tick = {0};
        Scheduler.every(1, () -> {
            for (int i = 0; i < 6; i++) {
                double angle = tick[0] / 8.0 + i / 6.0 * 2 * Math.PI;
                Fx.particles(level, "cloud",
                        center.add(Math.cos(angle) * radius * 0.8, 0.4, Math.sin(angle) * radius * 0.8),
                        2, 0.15, 0.15, 0.15, 0.01);
            }
            Fx.particles(level, "gust", center.add(0, 0.5, 0), 1, 0.4, 0.2, 0.4, 0);
            if (tick[0] % 10 == 0) {
                List<LivingEntity> caught = Fx.living(level, center, radius);
                for (LivingEntity living : caught) {
                    if (living == thrower) {
                        continue;
                    }
                    Fx.effect(living, "slowness", slowTicks, Math.max(0, slowness - 1), true, true);
                    if (living instanceof ServerPlayer hit) {
                        hit.getCooldowns().addCooldown(new ItemStack(Items.WIND_CHARGE), lockTicks);
                    }
                }
            }
            return ++tick[0] < lifetime;
        });
    }

    // ---- lightning backstab ----

    private static void backstab(ServerPlayer player) {
        if (!Abilities.canUse(player, "speed-gale-clouds")) {
            return;
        }
        int range = Config.getInt("abilities.speed-backstab.range", 20);
        LivingEntity found = Fx.lookingAt(player, range, 0.5, entity -> entity instanceof ServerPlayer);
        if (!(found instanceof ServerPlayer target)) {
            Abilities.tell(player, "\u00a7cNo target player found in range (" + range + "m)!");
            return;
        }
        if (Fx.trusted(player, target)) {
            Abilities.tell(player, "\u00a7cCannot target a trusted player!");
            return;
        }
        ServerLevel level = Fx.level(player);
        Vec3 departure = player.position();
        Vec3 facing = target.getLookAngle().multiply(1, 0, 1);
        facing = facing.lengthSqr() < 0.01 ? new Vec3(0, 0, -1) : facing.normalize();
        Vec3 behind = target.position().subtract(facing.scale(1.5));
        Fx.teleport(player, level, behind, target.getYRot(), target.getXRot());
        Vec3 step = behind.subtract(departure);
        double distance = step.length();
        if (distance > 0) {
            Vec3 unit = step.normalize();
            for (double d = 0; d < distance; d += 0.5) {
                Vec3 at = departure.add(unit.scale(d));
                Fx.particles(level, "electric_spark", at, 2, 0.1, 0.1, 0.1, 0.05);
                Fx.particles(level, Fx.dust(0xFFFF64, 1.2), at, 1, 0.05, 0.05, 0.05, 0);
            }
        }
        lightning(level, behind);
        Fx.sound(level, behind, "entity.lightning_bolt.thunder", 1.0, 1.2);
        double damage = Config.getDouble("abilities.speed-backstab.damage", 6.0);
        int lock = Config.getInt("abilities.speed-backstab.wind-charge-cooldown-seconds", 5);
        Fx.trueDamage(target, player, damage);
        Fx.sound(target, "entity.player.hurt", 1.0, 1.0);
        target.getCooldowns().addCooldown(new ItemStack(Items.WIND_CHARGE), lock * 20);
        Abilities.tell(target, "\u00a7c\u00a7l\u26a1 Your wind charges have been disabled for " + lock + " seconds!");
        Abilities.tell(target, "\u00a7c\u00a7l\u26a1 " + player.getScoreboardName()
                + " struck you from behind dealing " + damage / 2 + " hearts true damage!");
        Abilities.tell(player, "\u00a7b\u00a7l\u26a1 Teleported behind \u00a7f" + target.getScoreboardName()
                + "\u00a7b dealing \u00a7c" + damage / 2 + " hearts true damage\u00a7b!");
        Abilities.used(player, "speed-gale-clouds");
    }

    // ---- passives ----

    @Override
    void passive(ServerPlayer player, int tier) {
        int ticks = Gems.passiveInterval() + 10;
        int speed = Config.getInt("passives.speed.tier" + tier + ".speed-level", tier == 1 ? 0 : 1);
        Fx.effect(player, "speed", ticks, speed, true, false);
        Fx.effect(player, "dolphins_grace", ticks, 0, true, false);
    }

    @Override
    void leave(ServerPlayer player) {
        UUID id = player.getUUID();
        Set<Charges> charges = new HashSet<>();
        charges.add(BLUR.remove(id));
        charges.add(GALE.remove(id));
        for (Charges charge : charges) {
            if (charge != null) {
                charge.expiry.cancel();
            }
        }
        Scheduler.Task storm = STORMS.remove(id);
        if (storm != null) {
            storm.cancel();
            Abilities.end(player, "speed-storm");
        }
    }

    @Override
    void stop(MinecraftServer server) {
        BLUR.clear();
        GALE.clear();
        STORMS.clear();
    }
}
