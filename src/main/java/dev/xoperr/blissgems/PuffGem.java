package dev.xoperr.blissgems;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

final class PuffGem {
    private static final DustParticleOptions WHITE_DUST = new DustParticleOptions(0xFFFFFF, 1.5f);
    // Looked up by id: the SoundEvents field name differs from the sound's id.
    private static final SoundEvent WIND_BURST =
            BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace("entity.breeze.wind_burst"));
    private static final Map<UUID, Integer> JUMPS = new HashMap<>();
    /** Players whose flight flag was set by us, so other sources of flight are left alone. */
    private static final Set<UUID> FLIGHT_GRANTED = new HashSet<>();
    private static final Set<UUID> FALL_IMMUNE = new HashSet<>();

    static void clear() {
        JUMPS.clear();
        FLIGHT_GRANTED.clear();
        FALL_IMMUNE.clear();
    }

    /** Flight is saved with the player, so take ours back before they leave. */
    static void leave(ServerPlayer player) {
        UUID id = player.getUUID();
        JUMPS.remove(id);
        FALL_IMMUNE.remove(id);
        if (FLIGHT_GRANTED.remove(id) && !player.isCreative() && !player.isSpectator()) {
            setFlight(player, false);
        }
    }

    private static int heldTier(ServerPlayer player) {
        int tier = GemItems.puffTier(player.getOffhandItem());
        return tier > 0 ? tier : GemItems.puffTier(player.getMainHandItem());
    }

    private static boolean passivesActive(ServerPlayer player) {
        return heldTier(player) > 0 && PlayerData.energy(player) >= 1;
    }

    /** Double jump: the client asks to start flying, we turn that into a jump. */
    static void tick(ServerPlayer player) {
        UUID id = player.getUUID();
        if (player.isCreative() || player.isSpectator()) {
            FLIGHT_GRANTED.remove(id);
            return;
        }
        if (!passivesActive(player)) {
            JUMPS.remove(id);
            if (FLIGHT_GRANTED.remove(id)) {
                setFlight(player, false);
            }
            return;
        }
        if (FLIGHT_GRANTED.contains(id) && player.getAbilities().flying) {
            jump(player);
        } else if (player.onGround()) {
            JUMPS.put(id, 2);
            if (!player.getAbilities().mayfly) {
                FLIGHT_GRANTED.add(id);
                setFlight(player, true);
            }
        }
    }

    private static void jump(ServerPlayer player) {
        UUID id = player.getUUID();
        int remaining = JUMPS.getOrDefault(id, 0);
        FLIGHT_GRANTED.remove(id);
        setFlight(player, false);
        if (remaining <= 0) {
            return;
        }
        JUMPS.put(id, remaining - 1);
        double velocity = Settings.getDouble("puff.tier" + heldTier(player) + ".double-jump-velocity");
        Vec3 motion = player.getDeltaMovement();
        push(player, new Vec3(motion.x, velocity, motion.z));
        particles(player, ParticleTypes.CLOUD, 20, 0.3, 0.1, 0.05);
        sound(player, SoundEvents.BREEZE_SHOOT, 0.5f, 1.5f);
        if (remaining > 1) {
            Scheduler.later(2, () -> {
                if (!player.onGround() && passivesActive(player) && !player.getAbilities().mayfly) {
                    FLIGHT_GRANTED.add(id);
                    setFlight(player, true);
                }
            });
        }
    }

    private static void setFlight(ServerPlayer player, boolean allowed) {
        player.getAbilities().mayfly = allowed;
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
    }

    static boolean cancelsDamage(ServerPlayer player, DamageSource source) {
        if (!source.is(DamageTypeTags.IS_FALL)) {
            return false;
        }
        return FALL_IMMUNE.remove(player.getUUID()) || passivesActive(player);
    }

    static void onHit(ServerPlayer attacker, ServerPlayer victim) {
        int tier = GemItems.puffTier(attacker.getMainHandItem());
        if (tier == 0 || PlayerData.trusts(attacker, victim) || PlayerData.energy(attacker) < 1
                || !Abilities.ready(attacker, "puff-launch")) {
            return;
        }
        PlayerData.startCooldown(attacker, "puff-launch");
        push(victim, new Vec3(0, Settings.getDouble("puff.tier" + tier + ".launch-velocity"), 0));
        sound(victim, WIND_BURST, 1.0f, 0.8f);
        particles(victim, ParticleTypes.CLOUD, 30, 0.5, 0.5, 0.1);
        Abilities.tell(victim, "\u00a7b\u00a7oYou've been launched into the sky!");
        Scheduler.later(60, () -> {
            if (victim.hasDisconnected()) {
                return;
            }
            push(victim, new Vec3(0, -3.5, 0));
            sound(victim, SoundEvents.BREEZE_LAND, 1.0f, 0.5f);
            Abilities.tell(victim, "\u00a7c\u00a7oYou're being slammed down!");
        });
    }

    static void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        if (slot != Abilities.Slot.PRIMARY && tier < 2) {
            Abilities.tell(player, "\u00a7c\u00a7oThis ability requires Tier 2!");
            return;
        }
        switch (slot) {
            case PRIMARY -> dash(player);
            case SECONDARY -> breezyBash(player);
            case TERTIARY -> groupBash(player);
            case QUATERNARY -> updraft(player);
        }
    }

    private static void dash(ServerPlayer player) {
        if (!Abilities.ready(player, "puff-dash")) {
            return;
        }
        Vec3 look = player.getLookAngle();
        double power = Settings.getDouble("puff.dash.power");
        push(player, new Vec3(look.x, Settings.getDouble("puff.dash.vertical"), look.z).scale(power));
        Scheduler.later(5, () -> {
            ServerLevel level = (ServerLevel) player.level();
            float damage = (float) Settings.getDouble("puff.dash.damage");
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                    player.getBoundingBox().inflate(2.5, 2.0, 2.5), entity -> entity != player)) {
                if (target instanceof ServerPlayer other && PlayerData.trusts(player, other)) {
                    continue;
                }
                target.hurtServer(level, level.damageSources().playerAttack(player), damage);
            }
        });
        sound(player, SoundEvents.BREEZE_SHOOT, 1.0f, 1.5f);
        particles(player, WHITE_DUST, 30, 0.5, 0.5, 0.0);
        particles(player, ParticleTypes.CLOUD, 20, 0.5, 0.5, 0.1);
        PlayerData.startCooldown(player, "puff-dash");
    }

    private static void breezyBash(ServerPlayer player) {
        if (!Abilities.ready(player, "puff-breezy-bash")) {
            return;
        }
        Vec3 motion = player.getDeltaMovement();
        push(player, new Vec3(motion.x, 2.0, motion.z));
        sound(player, SoundEvents.BREEZE_JUMP, 1.0f, 1.0f);
        particles(player, WHITE_DUST, 50, 1.0, 1.0, 0.0);
        particles(player, ParticleTypes.CLOUD, 40, 1.0, 1.0, 0.2);
        UUID id = player.getUUID();
        FALL_IMMUNE.add(id);
        Scheduler.later(200, () -> FALL_IMMUNE.remove(id));
        PlayerData.startCooldown(player, "puff-breezy-bash");
    }

    private static List<ServerPlayer> enemiesWithin(ServerPlayer player, double radius) {
        return ((ServerLevel) player.level()).getEntitiesOfClass(ServerPlayer.class,
                player.getBoundingBox().inflate(radius),
                other -> other != player && !other.isSpectator() && !PlayerData.trusts(player, other));
    }

    private static void updraft(ServerPlayer player) {
        if (!Abilities.ready(player, "puff-updraft")) {
            return;
        }
        double velocity = Settings.getDouble("puff.updraft.velocity");
        for (ServerPlayer target : enemiesWithin(player, Settings.getDouble("puff.updraft.radius"))) {
            push(target, new Vec3(0, velocity, 0));
            sound(target, WIND_BURST, 1.0f, 0.8f);
            particles(target, ParticleTypes.CLOUD, 30, 0.5, 0.5, 0.1);
            Abilities.tell(target, "\u00a7b\u00a7oAn updraft flings you into the sky!");
        }
        particles(player, WHITE_DUST, 60, 2.0, 1.0, 0.0);
        particles(player, ParticleTypes.GUST, 20, 2.0, 0.5, 0.0);
        sound(player, SoundEvents.BREEZE_JUMP, 1.0f, 0.7f);
        PlayerData.startCooldown(player, "puff-updraft");
    }

    private static void groupBash(ServerPlayer player) {
        if (!Abilities.ready(player, "puff-group-bash")) {
            return;
        }
        double knockback = Settings.getDouble("puff.group-bash.knockback");
        for (ServerPlayer target : enemiesWithin(player, Settings.getDouble("puff.group-bash.radius"))) {
            Vec3 away = target.position().subtract(player.position());
            if (away.lengthSqr() < 0.01) {
                away = new Vec3(1, 0, 0);
            }
            away = away.normalize().scale(knockback);
            push(target, new Vec3(away.x, 1.5, away.z));
            Abilities.tell(target, "\u00a7f\u00a7oA gust of wind blows you away!");
        }
        particles(player, WHITE_DUST, 60, 2.0, 1.0, 0.0);
        particles(player, ParticleTypes.CLOUD, 50, 2.0, 0.5, 0.1);
        sound(player, WIND_BURST, 1.0f, 0.8f);
        PlayerData.startCooldown(player, "puff-group-bash");
    }

    private static void push(ServerPlayer player, Vec3 velocity) {
        player.setDeltaMovement(velocity);
        player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    private static void particles(ServerPlayer at, ParticleOptions type, int count,
                                  double spread, double height, double speed) {
        ((ServerLevel) at.level()).sendParticles(type, at.getX(), at.getY() + 0.5, at.getZ(),
                count, spread, height, spread, speed);
    }

    private static void sound(ServerPlayer at, SoundEvent sound, float volume, float pitch) {
        at.level().playSound(null, at.getX(), at.getY(), at.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
    }

    private static void sound(ServerPlayer at, Holder<SoundEvent> sound, float volume, float pitch) {
        sound(at, sound.value(), volume, pitch);
    }
}
