package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

/** Port of StrengthAbilities and the Strength passives. */
final class StrengthGem extends Gem {
    private static final int RED = 0xC7000A;
    private static final Set<String> STRIPPABLE = Set.of("speed", "strength", "regeneration", "fire_resistance",
            "water_breathing", "invisibility", "night_vision", "absorption", "health_boost", "resistance", "haste",
            "jump_boost", "conduit_power", "dolphins_grace", "luck", "hero_of_the_village", "slow_falling",
            "saturation");

    private static final class Chad {
        int hits;
        long expiry;
    }

    private final Map<UUID, Chad> chads = new HashMap<>();
    /** Victim to the game time of the last empowered hit, so hits during invulnerability are not used up. */
    private final Map<UUID, Long> lastEmpowered = new HashMap<>();
    private final Map<UUID, Scheduler.Task> tracking = new HashMap<>();
    private final Map<UUID, UUID> targets = new HashMap<>();

    StrengthGem() {
        super("strength");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        // Every Strength ability needs Tier 2 in the plugin, including the primary.
        if (!Abilities.requireTier2(player, tier)) {
            return;
        }
        switch (slot) {
            case PRIMARY -> chad(player);
            case SECONDARY -> frailer(player);
            case TERTIARY -> stalker(player);
            case QUATERNARY -> nullify(player);
            default -> { }
        }
    }

    @Override
    void passive(ServerPlayer player, int tier) {
        int level = Config.getInt("passives.strength.tier" + tier + ".strength-level", tier == 1 ? 0 : 1);
        int duration = Gems.passiveInterval() + 10;
        MobEffectInstance current = player.getEffect(MobEffects.STRENGTH);
        if (current != null && (current.getAmplifier() > level
                || current.getAmplifier() == level && current.getDuration() > duration + 5)) {
            return;
        }
        Fx.effect(player, MobEffects.STRENGTH, duration, level, true, false);
    }

    private static boolean holding(ServerPlayer player) {
        return GemItems.idOf(player.getMainHandItem()).startsWith("strength_gem")
                || GemItems.idOf(player.getOffhandItem()).startsWith("strength_gem");
    }

    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        // Direct hits only, not arrows or potions.
        if (!Gems.passivesActive(attacker) || source.getDirectEntity() != attacker) {
            return amount;
        }
        if (holding(attacker) && !Fx.trusted(attacker, victim)) {
            int tier = Gems.tierFor(attacker, type);
            double max = Config.getDouble("passives.strength.tier" + tier + ".bloodthorns-max-bonus-damage",
                    tier == 1 ? 7.0 : 10.0);
            double bonus = max * (1.0 - attacker.getHealth() / attacker.getMaxHealth());
            if (bonus > 0.1) {
                amount += (float) bonus;
                Vec3 at = victim.position().add(0, 1, 0);
                Fx.particles(Fx.level(victim), Fx.dust(RED, 1.0), at, Math.min((int) (bonus * 3), 30),
                        0.3, 0.3, 0.3, 0);
                Fx.particles(Fx.level(victim), "damage_indicator", at, Math.min((int) (bonus * 2), 15),
                        0.3, 0.3, 0.3, 0);
            }
        }
        return amount + chadBonus(attacker, victim);
    }

    private float chadBonus(ServerPlayer attacker, LivingEntity victim) {
        Chad chad = chads.get(attacker.getUUID());
        if (chad == null) {
            return 0;
        }
        long now = attacker.level().getGameTime();
        if (now > chad.expiry) {
            chads.remove(attacker.getUUID());
            return 0;
        }
        Long last = lastEmpowered.get(victim.getUUID());
        if (last != null && now - last < 10) {
            return 0;
        }
        lastEmpowered.put(victim.getUUID(), now);
        if (--chad.hits <= 0) {
            chads.remove(attacker.getUUID());
            Abilities.end(attacker, "strength-chad");
        }
        Vec3 at = victim.position().add(0, 1, 0);
        Fx.particles(Fx.level(victim), Fx.dust(RED, 2.0), at, 50, 0.8, 0.8, 0.8, 0);
        Fx.particles(Fx.level(victim), "crit", at, 30, 0.5, 0.5, 0.5, 0.3);
        Fx.particles(Fx.level(victim), "sweep_attack", at, 10, 0.5, 0.5, 0.5, 0);
        Fx.sound(victim, "entity.player.attack.crit", 1.0, 0.7);
        return (float) Config.getDouble("abilities.strength-chad.bonus-damage", 4.0);
    }

    private void chad(ServerPlayer player) {
        if (!Abilities.canUse(player, "strength-chad")) {
            return;
        }
        int seconds = Config.getInt("abilities.strength-chad.duration", 10);
        Chad chad = new Chad();
        chad.hits = Config.getInt("abilities.strength-chad.empowered-hits", 4);
        chad.expiry = player.level().getGameTime() + seconds * 20L;
        chads.put(player.getUUID(), chad);
        Vec3 at = player.position().add(0, 1, 0);
        Fx.particles(Fx.level(player), Fx.dust(RED, 1.6), at, 45, 0.5, 0.9, 0.5, 0);
        Fx.particles(Fx.level(player), "crit", at, 25, 0.5, 0.9, 0.5, 0.4);
        Fx.soundTo(player, "item.totem.use", 0.7, 1.4);
        Fx.soundTo(player, "entity.player.attack.strong", 1.0, 0.6);
        Abilities.usedFor(player, "strength-chad", seconds);
        Abilities.announce(player, "Chad Strength");
        Abilities.tell(player, "\u00a7c\u00a7l\u2694 \u00a7cYour next \u00a7l" + chad.hits
                + "\u00a7c hits are empowered for \u00a7l" + seconds + "s\u00a7c!");
    }

    /** The living thing being looked at, or null after telling the player why not. */
    private static LivingEntity target(ServerPlayer player, int range, String refusal) {
        LivingEntity target = Fx.lookingAt(player, range, 0, entity -> true);
        if (target == null) {
            Abilities.tell(player, "\u00a7cNo target found!");
            return null;
        }
        if (Fx.trusted(player, target)) {
            Abilities.tell(player, refusal);
            return null;
        }
        return target;
    }

    private void nullify(ServerPlayer player) {
        if (!Abilities.canUse(player, "strength-nullify")) {
            return;
        }
        LivingEntity target = target(player, Config.getInt("abilities.strength-nullify.range", 20),
                "\u00a7cYou cannot nullify a trusted player!");
        if (target == null) {
            return;
        }
        List<MobEffectInstance> stripped = target.getActiveEffects().stream()
                .filter(effect -> !effect.isAmbient() && STRIPPABLE.contains(
                        BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).getPath()))
                .map(MobEffectInstance::new)
                .toList();
        stripped.forEach(effect -> target.removeEffect(effect.getEffect()));
        int ticks = Config.getInt("abilities.strength-nullify.duration", 8) * 20;
        if (ticks > 0 && !stripped.isEmpty()) {
            Scheduler.later(ticks, () -> {
                if (!target.isAlive() || target.isRemoved()) {
                    return;
                }
                for (MobEffectInstance effect : stripped) {
                    int left = effect.getDuration() - ticks;
                    if (left > 0) {
                        target.addEffect(new MobEffectInstance(effect.getEffect(), left, effect.getAmplifier(),
                                effect.isAmbient(), effect.isVisible(), effect.showIcon()));
                    }
                }
            });
        }
        Vec3 at = target.position().add(0, 1, 0);
        Fx.particles(Fx.level(target), Fx.dust(RED, 1.5), at, 40, 0.5, 0.8, 0.5, 0);
        Fx.particles(Fx.level(target), "smoke", at, 30, 0.5, 0.8, 0.5, 0.05);
        Fx.particles(Fx.level(target), "sweep_attack", at, 10, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "entity.wither.break_block", 0.8, 1.2);
        Fx.sound(target, "entity.wither.break_block", 0.8, 1.2);
        Abilities.used(player, "strength-nullify");
        Abilities.announce(player, "Nullify");
        String name = target instanceof ServerPlayer other ? other.getScoreboardName() : "target";
        Abilities.tell(player, "\u00a77(Stripped " + stripped.size() + " effects from " + name + ")");
        if (target instanceof ServerPlayer other) {
            Abilities.tell(other, "\u00a7c\u00a7oYour potion effects have been nullified!");
        }
    }

    private void frailer(ServerPlayer player) {
        if (!Abilities.canUse(player, "strength-frailer")) {
            return;
        }
        LivingEntity target = target(player, Config.getInt("abilities.strength-frailer.range", 15),
                "\u00a7cYou cannot use Frailer on a trusted player!");
        if (target == null) {
            return;
        }
        Fx.effectLevel(target, MobEffects.WEAKNESS,
                Config.getInt("abilities.durations.strength-frailer-weakness", 20) * 20,
                "abilities.strength-frailer.weakness-level", 1, false, true);
        Fx.effectLevel(target, MobEffects.WITHER,
                Config.getInt("abilities.durations.strength-frailer-wither", 40) * 20,
                "abilities.strength-frailer.wither-level", 1, false, true);
        Fx.effectLevel(target, MobEffects.SLOWNESS,
                Config.getInt("abilities.durations.strength-frailer-slowness", 20) * 20,
                "abilities.strength-frailer.slowness-level", 2, false, true);
        Vec3 at = target.position().add(0, 1, 0);
        Fx.particles(Fx.level(target), Fx.dust(RED, 1.5), at, 40, 0.5, 0.8, 0.5, 0);
        Fx.particles(Fx.level(target), "smoke", at, 25, 0.5, 0.8, 0.5, 0.05);
        Fx.particles(Fx.level(target), "crimson_spore", at, 30, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "entity.wither.hurt", 1.0, 0.8);
        Fx.sound(target, "entity.wither.hurt", 1.0, 0.8);
        Abilities.used(player, "strength-frailer");
        Abilities.announce(player, "Frailer Power");
        if (target instanceof ServerPlayer other) {
            Abilities.tell(other, "\u00a7c\u00a7oYou have been weakened by Frailer Power!");
        }
    }

    private void stalker(ServerPlayer player) {
        if (!Abilities.canUse(player, "strength-shadow-stalker")) {
            return;
        }
        // Off hand too: the plugin's 5.1.9 fix.
        ItemStack item = player.getMainHandItem();
        UUID found = trackable(item);
        if (found == null) {
            item = player.getOffhandItem();
            found = trackable(item);
        }
        if (found == null) {
            Abilities.tell(player, "\u00a7c\u00a7oHold a player head or an item owned by your target!");
            return;
        }
        UUID targetId = found;
        UUID id = player.getUUID();
        if (targetId.equals(id)) {
            Abilities.tell(player, "\u00a7c\u00a7oYou cannot track yourself!");
            return;
        }
        var players = Fx.level(player).getServer().getPlayerList();
        ServerPlayer target = players.getPlayer(targetId);
        if (target == null) {
            Abilities.tell(player, "\u00a7c\u00a7oTarget player is not online!");
            return;
        }
        item.shrink(1);
        int seconds = Config.getInt("abilities.strength-shadow-stalker.duration", 60);
        int invisibleRange = Config.getInt("abilities.strength-shadow-stalker.invisibility-max-range", 2500);
        targets.put(id, targetId);
        String key = "stalked." + targetId;
        String before = PlayerData.extra(player, key);
        int times = (before == null ? 0 : Integer.parseInt(before)) + 1;
        PlayerData.setExtra(player, key, Integer.toString(times));
        if (times > Progress.progress(player, Achievement.ITS_RABBIT_SEASON)) {
            Progress.progress(player, Achievement.ITS_RABBIT_SEASON, times);
        }
        Abilities.tell(player, "\u00a75\u00a7l\u2620 \u00a7dNow tracking \u00a7f" + target.getScoreboardName()
                + "\u00a7d.");
        Abilities.tell(target, "\u00a7c\u00a7l\u26a0 \u00a7c\u00a7oYou are being hunted...");
        Fx.soundTo(target, "entity.warden.nearby_closer", 0.7, 1.5);
        Fx.particles(Fx.level(player), Fx.dust(RED, 1.5), player.position().add(0, 1, 0), 40, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "entity.warden.sniff", 1.0, 1.2);
        int[] ticks = {0};
        tracking.put(id, Scheduler.every(1, () -> {
            ServerPlayer tracker = players.getPlayer(id);
            ServerPlayer tracked = players.getPlayer(targetId);
            if (tracker == null || tracked == null || ticks[0] >= seconds * 20) {
                endTracking(tracker != null ? tracker : player);
                return false;
            }
            ticks[0]++;
            boolean sameWorld = tracker.level() == tracked.level();
            if (ticks[0] % 20 == 0) {
                track(tracker, tracked, sameWorld, invisibleRange);
                if (ticks[0] % 40 == 0 && sameWorld) {
                    Fx.particles(Fx.level(tracker), Fx.dust(RED, 0.6), tracker.position().add(0, 2.2, 0), 3,
                            0.15, 0.1, 0.15, 0);
                }
            }
            if (ticks[0] % 4 == 0 && sameWorld) {
                beam(tracker, tracked.position().add(0, 1, 0));
            }
            return true;
        }));
        Abilities.usedFor(player, "strength-shadow-stalker", seconds);
        Abilities.tell(player, "\u00a7c\u00a7l\u2620 Shadow Stalker \u00a77Tracking \u00a7c"
                + target.getScoreboardName() + " \u00a77for " + seconds + " seconds.");
    }

    /** The player a head belongs to, or the recorded owner of an item. */
    private static UUID trackable(ItemStack item) {
        if (item.isEmpty()) {
            return null;
        }
        ResolvableProfile profile = item.get(DataComponents.PROFILE);
        if (profile != null) {
            UUID head = profile.partialProfile().id();
            if (head != null && head.getMostSignificantBits() + head.getLeastSignificantBits() != 0) {
                return head;
            }
        }
        return Ownership.owner(item);
    }

    private static void track(ServerPlayer tracker, ServerPlayer tracked, boolean sameWorld, int invisibleRange) {
        String name = tracked.getScoreboardName();
        if (!sameWorld) {
            Hud.send(tracker, "\u00a7c\u00a7lTRACKING \u00a77\u2026 \u00a7c" + name + " \u00a77(different dimension)");
            return;
        }
        double distance = tracker.position().distanceTo(tracked.position());
        if (tracked.hasEffect(MobEffects.INVISIBILITY) && distance > invisibleRange) {
            // The plugin sends this one to the hunted player.
            Hud.send(tracked, "\u00a7c\u00a7lTRACKING \u00a77\u2026 \u00a7c" + name + " \u00a77(invisible, too far)");
            return;
        }
        String arrow = arrow(tracker, tracked.position());
        String text = arrow + " \u00a7c" + name + " \u00a77" + (int) distance + "m";
        Hud.send(tracker, "\u00a7c\u00a7lTRACKING \u00a77" + text);
        for (ServerPlayer friend : Fx.players(Fx.level(tracker), tracker.position(), 50)) {
            if (friend != tracker && Fx.trusted(tracker, friend) && friend.distanceTo(tracker) < 50) {
                Hud.send(friend, "\u00a78[\u00a7cTRACK\u00a78] \u00a77" + text);
            }
        }
    }

    private static String arrow(ServerPlayer from, Vec3 to) {
        Vec3 direction = to.subtract(from.position()).normalize();
        double relative = Math.atan2(direction.z, direction.x) - Math.toRadians(from.getYRot());
        relative = Math.atan2(Math.sin(relative), Math.cos(relative));
        if (relative > -Math.PI / 4 && relative <= Math.PI / 4) {
            return "\u2192";
        }
        if (relative > Math.PI / 4 && relative <= 3 * Math.PI / 4) {
            return "\u2193";
        }
        return relative > -3 * Math.PI / 4 && relative <= -Math.PI / 4 ? "\u2191" : "\u2190";
    }

    /** Only the tracker sees it. */
    private static void beam(ServerPlayer tracker, Vec3 target) {
        Vec3 from = tracker.getEyePosition();
        double distance = from.distanceTo(target);
        if (distance < 0.1) {
            return;
        }
        Vec3 step = target.subtract(from).scale(0.5 / distance);
        var dust = Fx.dust(RED, 0.9);
        // Capped: past this the client would not draw them anyway.
        int points = (int) (Math.min(distance, 128) / 0.5);
        for (int i = 1; i <= points; i++) {
            Vec3 at = from.add(step.scale(i));
            Fx.level(tracker).sendParticles(tracker, dust, true, true, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
    }

    private void endTracking(ServerPlayer player) {
        UUID id = player.getUUID();
        UUID targetId = targets.remove(id);
        Scheduler.Task task = tracking.remove(id);
        if (task != null) {
            task.cancel();
        }
        if (targetId == null && task == null) {
            return;
        }
        Abilities.end(player, "strength-shadow-stalker");
        Abilities.tell(player, "\u00a7c\u00a7oShadow Stalker tracking ended.");
        ServerPlayer tracked = Fx.level(player).getServer().getPlayerList().getPlayer(targetId);
        if (tracked != null) {
            Abilities.tell(tracked, "\u00a7a\u00a7oYou are no longer being hunted.");
        }
    }

    @Override
    void leave(ServerPlayer player) {
        endTracking(player);
        chads.remove(player.getUUID());
    }

    @Override
    void stop(net.minecraft.server.MinecraftServer server) {
        chads.clear();
        lastEmpowered.clear();
        tracking.clear();
        targets.clear();
    }
}
