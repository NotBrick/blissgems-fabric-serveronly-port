package com.notbrick.blissgems;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Ender pearl cooldown and the bonus damage against Broken players. */
public final class Combat {
    static void register() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            ItemStack stack = player.getItemInHand(hand);
            int seconds = Config.getInt("combat.ender-pearl-cooldown-seconds", 15);
            if (player instanceof ServerPlayer serverPlayer && seconds > 0 && stack.is(Items.ENDER_PEARL)
                    && !serverPlayer.getCooldowns().isOnCooldown(stack)) {
                // Next tick, so it replaces vanilla's one second cooldown.
                Scheduler.later(1, () -> serverPlayer.getCooldowns()
                        .addCooldown(new ItemStack(Items.ENDER_PEARL), seconds * 20));
            }
            return InteractionResult.PASS;
        });
    }

    public static float damage(LivingEntity victim, DamageSource source, float amount) {
        if (!(victim instanceof ServerPlayer hurt) || !(source.getEntity() instanceof ServerPlayer attacker)
                || attacker == hurt || PlayerData.energy(hurt) > 0) {
            return amount;
        }
        if (Stages.enabled()) {
            return gemHolder(attacker) ? (float) (amount * Stages.brokenDamageMultiplier(hurt)) : amount;
        }
        if (!Config.getBoolean("combat.broken-gem-bonus.enabled", true)
                || !Protection.isGemStack(attacker.getOffhandItem())) {
            return amount;
        }
        double multiplier = Config.getDouble("combat.broken-gem-bonus.damage-multiplier", 1.5);
        return multiplier > 1 ? (float) (amount * multiplier) : amount;
    }

    private static boolean gemHolder(ServerPlayer player) {
        return Protection.isGemStack(player.getOffhandItem()) || Protection.isGemStack(player.getMainHandItem());
    }
}
