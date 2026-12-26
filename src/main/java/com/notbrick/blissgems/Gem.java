package com.notbrick.blissgems;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** One gem. Every hook is called for every player, so implementations check ownership themselves. */
abstract class Gem {
    final String type;

    Gem(String type) {
        this.type = type;
    }

    boolean has(ServerPlayer player) {
        return Gems.has(player, type);
    }

    boolean active(ServerPlayer player) {
        return Gems.passivesActive(player) && has(player);
    }

    int tier(ServerPlayer player) {
        return Gems.tierFor(player, type);
    }

    abstract void use(ServerPlayer player, int tier, Abilities.Slot slot);

    /** Every passive-update-interval, while this is the player's passive gem. */
    void passive(ServerPlayer player, int tier) {
    }

    /** Every server tick. */
    void tick(ServerPlayer player) {
    }

    /** True while the gem is drawing its own action bar. */
    boolean charging(ServerPlayer player) {
        return false;
    }

    /** True to cancel damage this player is about to take. */
    boolean cancelsDamage(ServerPlayer victim, DamageSource source, float amount) {
        return false;
    }

    /** Changes damage a player is about to deal. */
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        return amount;
    }

    /** Changes damage a player is about to take. */
    float incoming(ServerPlayer victim, DamageSource source, float amount) {
        return amount;
    }

    /** A direct hit that did damage. */
    void onHit(ServerPlayer attacker, LivingEntity victim) {
    }

    void onKill(ServerPlayer killer, LivingEntity dead) {
    }

    /** Disconnect or death: stop anything running for this player. */
    void leave(ServerPlayer player) {
    }

    void stop(MinecraftServer server) {
    }
}
