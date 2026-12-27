package com.notbrick.blissgems;

import net.minecraft.server.level.ServerPlayer;

/**
 * Energy stages: the lower a gem's energy, the longer its cooldowns, and a Broken player takes more gem
 * damage. The ability and passive lock-outs at 1 and 0 energy apply whether or not stages are enabled.
 */
final class Stages {
    static boolean enabled() {
        return Config.getBoolean("energy.stages.enabled", true);
    }

    static double cooldownMultiplier(ServerPlayer player) {
        if (!enabled()) {
            return 1;
        }
        int energy = PlayerData.energy(player);
        String stage = energy >= 5 ? "pristine" : energy == 4 ? "scratched" : energy == 3 ? "cracked"
                : energy == 2 ? "shattered" : "ruined";
        double fallback = energy >= 5 ? 1.0 : energy == 4 ? 1.15 : energy == 3 ? 1.35 : energy == 2 ? 1.6 : 2.0;
        return Math.max(0, Config.getDouble("energy.stages.cooldown-multipliers." + stage, fallback));
    }

    /** Damage from a gem holder to a Broken player. 1 if stages are off or the victim has energy. */
    static double brokenDamageMultiplier(ServerPlayer victim) {
        if (!enabled() || PlayerData.energy(victim) > 0) {
            return 1;
        }
        return Math.max(1, Config.getDouble("energy.stages.broken-incoming-damage-multiplier", 2.0));
    }
}
