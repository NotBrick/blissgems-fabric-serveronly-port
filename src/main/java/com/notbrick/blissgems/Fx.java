package com.notbrick.blissgems;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The handful of Bukkit conveniences the gems rely on. Registry entries are looked up by id. */
public final class Fx {
    static final int FIRE_ORANGE = 0xFF7800;
    static final int ASTRA_PURPLE = 0xAA00FF;

    static ServerLevel level(Entity entity) {
        return (ServerLevel) entity.level();
    }

    static void tell(ServerPlayer player, String legacy) {
        player.sendSystemMessage(Text.legacy(legacy, null));
    }

    // ---- particles ----

    static ParticleOptions particle(String name) {
        return BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.withDefaultNamespace(name))
                instanceof ParticleOptions options ? options : null;
    }

    static DustParticleOptions dust(int rgb, double size) {
        return new DustParticleOptions(rgb, (float) size);
    }

    static void particles(ServerLevel level, ParticleOptions type, Vec3 at, int count,
                          double dx, double dy, double dz, double speed) {
        if (type != null) {
            level.sendParticles(type, at.x, at.y, at.z, count, dx, dy, dz, speed);
        }
    }

    static void particles(ServerLevel level, String name, Vec3 at, int count,
                          double dx, double dy, double dz, double speed) {
        particles(level, particle(name), at, count, dx, dy, dz, speed);
    }

    /** Particles around an entity's feet plus up. */
    static void particles(Entity entity, String name, double up, int count, double spread, double speed) {
        particles(level(entity), name, entity.position().add(0, up, 0), count, spread, spread, spread, speed);
    }

    /** A flat ring of particles. */
    static void ring(ServerLevel level, ParticleOptions type, Vec3 center, double radius, int points, double up,
                     int count) {
        for (int i = 0; i < points; i++) {
            double angle = i * Math.PI * 2 / points;
            particles(level, type, center.add(Math.cos(angle) * radius, up, Math.sin(angle) * radius),
                    count, 0.1, 0.1, 0.1, 0);
        }
    }

    // ---- sounds ----

    private static SoundEvent soundEvent(String id) {
        return BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(id));
    }

    /** Heard by everyone nearby. Takes vanilla ids such as entity.blaze.shoot. */
    static void sound(ServerLevel level, Vec3 at, String id, double volume, double pitch) {
        SoundEvent sound = soundEvent(id);
        if (sound != null) {
            level.playSound(null, at.x, at.y, at.z, sound, SoundSource.PLAYERS, (float) volume, (float) pitch);
        }
    }

    static void sound(Entity at, String id, double volume, double pitch) {
        sound(level(at), at.position(), id, volume, pitch);
    }

    /** Heard only by this player, like Bukkit's Player#playSound. */
    static void soundTo(ServerPlayer player, String id, double volume, double pitch) {
        SoundEvent sound = soundEvent(id);
        if (sound != null) {
            player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                    SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(),
                    (float) volume, (float) pitch, player.getRandom().nextLong()));
        }
    }

    // ---- effects, damage, movement ----

    static void effect(LivingEntity target, Holder<MobEffect> effect, int ticks, int amplifier,
                       boolean ambient, boolean particles) {
        target.addEffect(new MobEffectInstance(effect, ticks, amplifier, ambient, particles, true));
    }

    static void effect(LivingEntity target, Holder<MobEffect> effect, int ticks, int amplifier) {
        effect(target, effect, ticks, amplifier, false, true);
    }

    /** Effects with no constant we can rely on, such as hero_of_the_village. */
    static void effect(LivingEntity target, String id, int ticks, int amplifier, boolean ambient, boolean particles) {
        BuiltInRegistries.MOB_EFFECT.get(Identifier.withDefaultNamespace(id))
                .ifPresent(holder -> effect(target, holder, ticks, amplifier, ambient, particles));
    }

    /** An effect whose level comes from config.yml, counted as in game. Level 0 turns it off. */
    static void effectLevel(LivingEntity target, Holder<MobEffect> effect, int ticks, String path, int fallback,
                            boolean ambient, boolean particles) {
        int level = Config.getInt(path, fallback);
        if (level > 0) {
            effect(target, effect, ticks, level - 1, ambient, particles);
        }
    }

    static void effectLevel(LivingEntity target, String id, int ticks, String path, int fallback,
                            boolean ambient, boolean particles) {
        int level = Config.getInt(path, fallback);
        if (level > 0) {
            effect(target, id, ticks, level - 1, ambient, particles);
        }
    }

    /** Damage credited to a player, like Bukkit's damage(amount, source). */
    static void damage(LivingEntity target, ServerPlayer source, double amount) {
        ServerLevel level = level(target);
        boolean before = abilityDamage;
        abilityDamage = true;
        try {
            target.hurtServer(level, level.damageSources().playerAttack(source), (float) amount);
        } finally {
            abilityDamage = before;
        }
    }

    /** True while an ability, not a weapon swing, is dealing damage. */
    static boolean abilityDamage;

    /** Damage that ignores armour, for the plugin's direct setHealth calls. Can kill. */
    static void trueDamage(LivingEntity target, ServerPlayer source, double amount) {
        if (target instanceof ServerPlayer victim && victim != source) {
            amount *= Stages.brokenDamageMultiplier(victim);
        }
        if (target.getHealth() - amount > 0) {
            target.setHealth((float) (target.getHealth() - amount));
        } else {
            ServerLevel level = level(target);
            target.hurtServer(level, level.damageSources().indirectMagic(source, source), 1000f);
        }
    }

    static void heal(LivingEntity target, double amount) {
        if (target.isAlive()) {
            target.setHealth((float) Math.min(target.getMaxHealth(), target.getHealth() + amount));
        }
    }

    static void velocity(Entity entity, Vec3 velocity) {
        entity.setDeltaMovement(velocity);
        if (entity instanceof ServerPlayer player) {
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
    }

    static void teleport(ServerPlayer player, ServerLevel level, Vec3 to, float yaw, float pitch) {
        player.teleportTo(level, to.x, to.y, to.z, Set.of(), yaw, pitch, true);
    }

    static void teleport(ServerPlayer player, ServerLevel level, Vec3 to) {
        teleport(player, level, to, player.getYRot(), player.getXRot());
    }

    // ---- targeting ----

    static boolean trusted(ServerPlayer owner, Entity other) {
        return other instanceof ServerPlayer player && PlayerData.trusts(owner, player);
    }

    static AABB box(Vec3 center, double radius) {
        return new AABB(center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius);
    }

    static List<LivingEntity> living(ServerLevel level, Vec3 center, double radius) {
        return level.getEntitiesOfClass(LivingEntity.class, box(center, radius),
                entity -> entity.isAlive() && !entity.isSpectator());
    }

    /** Living things near the player that are not the player and not trusted by them. */
    static List<LivingEntity> enemies(ServerPlayer player, Vec3 center, double radius) {
        return living(level(player), center, radius).stream()
                .filter(entity -> entity != player && !trusted(player, entity)).toList();
    }

    static List<ServerPlayer> players(ServerLevel level, Vec3 center, double radius) {
        return level.getEntitiesOfClass(ServerPlayer.class, box(center, radius),
                player -> player.isAlive() && !player.isSpectator());
    }

    static List<ServerPlayer> enemyPlayers(ServerPlayer player, double radius) {
        return players(level(player), player.position(), radius).stream()
                .filter(other -> other != player && !trusted(player, other)).toList();
    }

    /** The first block along the player's view, or null. */
    static BlockHitResult lookingAtBlock(ServerPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = level(player).clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(range)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS ? null : hit;
    }

    /** The nearest living thing along the view, ignoring blocks, like Bukkit's rayTraceEntities. */
    static LivingEntity lookingAt(ServerPlayer player, double range, double grow, Predicate<LivingEntity> filter) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity entity : level(player).getEntitiesOfClass(LivingEntity.class,
                new AABB(eye, end).inflate(grow + 1),
                candidate -> candidate != player && candidate.isAlive() && !candidate.isSpectator()
                        && filter.test(candidate))) {
            AABB bounds = entity.getBoundingBox().inflate(grow);
            var hit = bounds.clip(eye, end);
            if (hit.isEmpty() && !bounds.contains(eye)) {
                continue;
            }
            double distance = entity.distanceToSqr(player);
            if (distance < bestDistance) {
                best = entity;
                bestDistance = distance;
            }
        }
        return best;
    }

    // ---- blocks ----

    static String blockName(ServerLevel level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath();
    }

    static void setBlock(ServerLevel level, BlockPos pos, String name) {
        level.setBlockAndUpdate(pos,
                BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState());
    }

    /** The highest motion-blocking block in this column. */
    static BlockPos surface(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        return new BlockPos(bx, level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) - 1, bz);
    }
}
