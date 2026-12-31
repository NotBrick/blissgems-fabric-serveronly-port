package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Port of LifeAbilities and the Life passives. */
final class LifeGem extends Gem {
    private static final int PINK = 0xFF00B4;
    private static final Identifier CIRCLE = Identifier.fromNamespaceAndPath("blissgems", "circle-of-life");
    private static final Identifier LOCK = Identifier.fromNamespaceAndPath("blissgems", "heart-lock");

    private final Map<UUID, Integer> food = new HashMap<>();
    private final Set<UUID> eatingApple = new HashSet<>();
    private final Set<UUID> shielded = new HashSet<>();
    private final Map<UUID, Long> shieldBlocked = new HashMap<>();

    LifeGem() {
        super("life");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        if (slot != Abilities.Slot.PRIMARY && !Abilities.requireTier2(player, tier)) {
            return;
        }
        switch (slot) {
            case PRIMARY -> drainer(player);
            case SECONDARY -> circle(player);
            case TERTIARY -> vortex(player);
            case QUATERNARY -> heartLock(player);
            default -> { }
        }
    }

    // ---- passives ----

    private static boolean offhand(ServerPlayer player) {
        return GemItems.idOf(player.getOffhandItem()).startsWith("life_gem") && Gems.passivesActive(player);
    }

    @Override
    void passive(ServerPlayer player, int tier) {
        player.removeEffect(MobEffects.WITHER);
        Fx.heal(player, Config.getDouble("passives.life.tier" + tier + ".heal-amount", tier == 1 ? 0.3 : 0.5));
        shield(player, tier);
    }

    /** Absorption from nearby blocks. A broken shield waits before returning, as fixed in 5.1.7. */
    private void shield(ServerPlayer player, int tier) {
        int perBlock = Config.getInt("passives.life.tier" + tier + ".absorption-per-block", 0);
        if (perBlock <= 0) {
            return;
        }
        UUID id = player.getUUID();
        long now = player.level().getGameTime();
        if (shielded.contains(id) && player.getAbsorptionAmount() <= 0) {
            shielded.remove(id);
            shieldBlocked.put(id, now + Config.getInt("passives.life.absorption-regen-seconds", 30) * 20L);
        }
        if (shieldBlocked.getOrDefault(id, 0L) > now) {
            return;
        }
        int radius = Config.getInt("passives.life.absorption-scan-radius", 5);
        int blocks = 0;
        var level = Fx.level(player);
        var center = player.blockPosition();
        for (var pos : net.minecraft.core.BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            BlockState state = level.getBlockState(pos);
            String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            if (!state.isAir() && (state.isSolid() || state.is(BlockTags.LEAVES) || name.contains("moss")
                    || name.contains("grass"))) {
                blocks++;
            }
        }
        int total = Math.min(blocks * perBlock, Config.getInt("passives.life.max-absorption-hearts", 20));
        if (total > 0) {
            Fx.effect(player, MobEffects.ABSORPTION, Gems.passiveInterval() + 10, Math.max(0, total / 2 - 1),
                    true, false);
            shielded.add(id);
        }
    }

    /** Extra saturation from food, and longer absorption from golden apples. */
    @Override
    void tick(ServerPlayer player) {
        UUID id = player.getUUID();
        int level = player.getFoodData().getFoodLevel();
        Integer before = food.put(id, level);
        if (before != null && level > before && offhand(player)) {
            int tier = Gems.tierFor(player, type);
            double multiplier = Config.getDouble("passives.life.tier" + tier + ".saturation-multiplier",
                    tier == 1 ? 1.5 : 2.0);
            player.getFoodData().setSaturation(
                    player.getFoodData().getSaturationLevel() + (float) ((level - before) * multiplier));
        }
        boolean apple = player.isUsingItem() && BuiltInRegistries.ITEM.getKey(player.getUseItem().getItem())
                .getPath().endsWith("golden_apple");
        if (apple && player.getUseItemRemainingTicks() <= 1) {
            eatingApple.add(id);
        } else if (!player.isUsingItem() && eatingApple.remove(id) && active(player)) {
            int tier = tier(player);
            Fx.effect(player, MobEffects.ABSORPTION, 2400,
                    Config.getInt("passives.life.tier" + tier + ".golden-apple-absorption-level", tier == 1 ? 0 : 1),
                    true, true);
            Fx.tell(player, "\u00a7a\u00a7oLife Gem enhanced your golden apple!");
        }
    }

    /** Extra damage to the undead. */
    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        if (source.getDirectEntity() != attacker || !offhand(attacker)
                || !BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(victim.getType())
                        .is(EntityTypeTags.SENSITIVE_TO_SMITE)) {
            return amount;
        }
        int tier = Gems.tierFor(attacker, type);
        return (float) (amount * Config.getDouble("passives.life.tier" + tier + ".undead-damage-multiplier",
                tier == 1 ? 2.0 : 3.0));
    }

    // ---- abilities ----

    private static int duration(String key) {
        return Config.getInt("abilities.durations." + key, 10);
    }

    private static LivingEntity target(ServerPlayer player, int range, String refusal) {
        LivingEntity target = Fx.lookingAt(player, range, 0, entity -> true);
        if (target == null) {
            Abilities.tell(player, "\u00a7cNo target found!");
        } else if (Fx.trusted(player, target)) {
            Abilities.tell(player, refusal);
            return null;
        }
        return target;
    }

    private void drainer(ServerPlayer player) {
        if (!Abilities.canUse(player, "life-drainer")) {
            return;
        }
        LivingEntity target = target(player, Config.getInt("abilities.life-drainer.range", 15),
                "\u00a7c\u00a7oYou cannot Heart Drain a trusted player!");
        if (target == null) {
            return;
        }
        int seconds = duration("life-drainer");
        Fx.effectLevel(target, MobEffects.WITHER, seconds * 20, "abilities.life-drainer.wither-level", 2,
                false, true);
        double steal = Config.getDouble("abilities.life-drainer.steal-hp", 4.0);
        if (steal > 0 && target.getHealth() > 0) {
            double drained = Math.min(steal, target.getHealth());
            Fx.damage(target, player, steal);
            Fx.heal(player, drained);
        }
        Vec3 at = target.position().add(0, 1, 0);
        Fx.particles(Fx.level(target), Fx.dust(PINK, 1.5), at, 30, 0.5, 0.5, 0.5, 0);
        Fx.particles(Fx.level(target), "sculk_soul", at, 20, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "entity.wither.hurt", 1.0, 1.5);
        Abilities.usedFor(player, "life-drainer", seconds);
        Abilities.announce(player, "Heart Drainer");
    }

    private static void modify(LivingEntity entity, Identifier id, double amount) {
        AttributeInstance health = entity.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && !health.hasModifier(id)) {
            health.addTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private static void unmodify(LivingEntity entity, Identifier id) {
        AttributeInstance health = entity.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.removeModifier(id);
            if (entity.getHealth() > entity.getMaxHealth()) {
                entity.setHealth(entity.getMaxHealth());
            }
        }
    }

    private void circle(ServerPlayer player) {
        if (!Abilities.canUse(player, "life-circle-of-life")) {
            return;
        }
        int seconds = duration("life-circle");
        double radius = Config.getDouble("abilities.life-circle.radius", 8.0);
        double up = Config.getDouble("abilities.life-circle.max-health-increase", 4.0);
        double down = Config.getDouble("abilities.life-circle.max-health-decrease", 4.0);
        Set<ServerPlayer> changed = new HashSet<>();
        Scheduler.Task pulse = Scheduler.every(20, () -> {
            if (player.hasDisconnected() || !player.isAlive()) {
                return false;
            }
            modify(player, CIRCLE, up);
            changed.add(player);
            Fx.effectLevel(player, MobEffects.REGENERATION, 40, "abilities.life-circle.regen-level", 2,
                    true, true);
            Vec3 center = player.position();
            for (LivingEntity other : Fx.living(Fx.level(player), center, radius)) {
                if (other == player) {
                    continue;
                }
                if (other instanceof ServerPlayer friend) {
                    boolean trusted = Fx.trusted(player, friend);
                    modify(friend, CIRCLE, trusted ? up : -down);
                    changed.add(friend);
                    if (trusted) {
                        Fx.effectLevel(friend, MobEffects.REGENERATION, 40,
                                "abilities.life-circle.regen-level", 2, true, true);
                        continue;
                    }
                }
                Fx.effectLevel(other, MobEffects.WITHER, 40, "abilities.life-circle.wither-level", 1,
                        false, true);
            }
            changed.removeIf(member -> {
                boolean gone = member != player
                        && (member.level() != player.level() || member.distanceTo(player) > radius);
                if (gone) {
                    unmodify(member, CIRCLE);
                }
                return gone;
            });
            var level = Fx.level(player);
            var dust = Fx.dust(PINK, 1.0);
            Fx.particles(level, dust, center.add(0, 1, 0), 30, 4, 0.5, 4, 0);
            Fx.particles(level, "heart", center.add(0, 1, 0), 20, 4, 0.5, 4, 0);
            Fx.particles(level, "sculk_soul", center.add(0, 0.5, 0), 30, 4, 0.2, 4, 0);
            Fx.particles(level, "happy_villager", center.add(0, 0.2, 0), 15, 3, 0.1, 3, 0);
            Fx.ring(level, dust, center, radius, 32, 0.2, 2);
            Fx.ring(level, Fx.particle("heart"), center, radius, 32, 1.0, 1);
            Fx.ring(level, Fx.particle("sculk_soul"), center, radius, 32, 1.8, 1);
            return true;
        });
        Scheduler.later(seconds * 20, () -> {
            pulse.cancel();
            changed.forEach(member -> unmodify(member, CIRCLE));
            changed.clear();
        });
        Abilities.usedFor(player, "life-circle-of-life", seconds);
        Abilities.announce(player, "Circle of Life");
    }

    private void vortex(ServerPlayer player) {
        if (!Abilities.canUse(player, "life-vitality-vortex")) {
            return;
        }
        int seconds = duration("life-vitality-vortex");
        String biome = Fx.level(player).getBiome(player.blockPosition()).getRegisteredName()
                .toUpperCase(Locale.ROOT);
        for (Map.Entry<String, Integer> effect : biomeEffects(biome)) {
            Fx.effect(player, effect.getKey(), seconds * 20,
                    Math.max(0, effect.getValue() + Config.getInt("abilities.life-vitality-vortex.level-bonus", 0)), true, true);
        }
        Vec3 at = player.position();
        Fx.particles(Fx.level(player), Fx.dust(PINK, 1.5), at.add(0, 1, 0), 50, 1, 1, 1, 0);
        Fx.particles(Fx.level(player), "heart", at.add(0, 1.5, 0), 15, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "block.beacon.activate", 1.0, 1.5);
        Abilities.usedFor(player, "life-vitality-vortex", seconds);
        Abilities.announce(player, "Vitality Vortex");
    }

    private static boolean any(String biome, String... parts) {
        for (String part : parts) {
            if (biome.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** Effect id to amplifier. The order of the checks is the plugin's. */
    private static List<Map.Entry<String, Integer>> biomeEffects(String biome) {
        if (any(biome, "FOREST", "PLAINS", "MEADOW")) {
            return List.of(Map.entry("regeneration", 1), Map.entry("saturation", 0));
        }
        if (any(biome, "DESERT", "BADLANDS", "SAVANNA")) {
            return List.of(Map.entry("fire_resistance", 0), Map.entry("strength", 0));
        }
        if (any(biome, "OCEAN", "RIVER", "BEACH", "SWAMP")) {
            return List.of(Map.entry("water_breathing", 0), Map.entry("dolphins_grace", 0));
        }
        if (any(biome, "TAIGA", "SNOWY", "FROZEN", "ICE")) {
            return List.of(Map.entry("resistance", 0), Map.entry("speed", 0));
        }
        if (any(biome, "JUNGLE")) {
            return List.of(Map.entry("speed", 1), Map.entry("jump_boost", 0));
        }
        if (any(biome, "NETHER", "CRIMSON", "WARPED", "BASALT", "SOUL_SAND")) {
            return List.of(Map.entry("fire_resistance", 0), Map.entry("strength", 1));
        }
        if (biome.contains("END") && !biome.contains("ENDER")) {
            return List.of(Map.entry("slow_falling", 0), Map.entry("night_vision", 0));
        }
        if (any(biome, "MOUNTAIN", "STONY", "CAVE", "DRIPSTONE", "LUSH", "DEEP_DARK")) {
            return List.of(Map.entry("haste", 1), Map.entry("night_vision", 0));
        }
        return List.of(Map.entry("regeneration", 0), Map.entry("speed", 0));
    }

    private void heartLock(ServerPlayer player) {
        if (!Abilities.canUse(player, "life-heart-lock")) {
            return;
        }
        LivingEntity target = target(player, Config.getInt("abilities.life-heart-lock.range", 15),
                "\u00a7c\u00a7oYou cannot Heart Lock a trusted player!");
        if (target == null) {
            return;
        }
        if (target.getAttribute(Attributes.MAX_HEALTH) == null) {
            Abilities.tell(player, "\u00a7cCannot Heart Lock this target!");
            return;
        }
        int seconds = duration("life-heart-lock");
        unmodify(target, LOCK);
        modify(target, LOCK, target.getHealth() - target.getMaxHealth());
        Scheduler.later(seconds * 20, () -> unmodify(target, LOCK));
        Vec3 at = target.position().add(0, 1, 0);
        Fx.particles(Fx.level(target), Fx.dust(PINK, 1.5), at, 30, 0.5, 0.5, 0.5, 0);
        Fx.particles(Fx.level(target), Fx.dust(0x960064, 1.2), at, 20, 0.5, 0.5, 0.5, 0);
        Fx.sound(target, "block.glass.break", 1.0, 0.5);
        Fx.soundTo(player, "block.glass.break", 0.5, 0.5);
        Abilities.usedFor(player, "life-heart-lock", seconds);
        Abilities.announce(player, "Heart Lock");
        if (target instanceof ServerPlayer other) {
            Abilities.tell(other, "\u00a7d\u00a7oYour max health has been locked!");
        }
    }

    @Override
    void leave(ServerPlayer player) {
        unmodify(player, CIRCLE);
        unmodify(player, LOCK);
        UUID id = player.getUUID();
        food.remove(id);
        eatingApple.remove(id);
        shielded.remove(id);
    }

    @Override
    void stop(net.minecraft.server.MinecraftServer server) {
        food.clear();
        eatingApple.clear();
        shielded.clear();
        shieldBlocked.clear();
    }
}
