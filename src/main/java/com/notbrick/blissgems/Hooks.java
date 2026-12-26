package com.notbrick.blissgems;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** The few things the mixins need, kept public so they can reach them. */
public final class Hooks {
    public static boolean totemFails(LivingEntity entity) {
        return entity instanceof ServerPlayer player && Gems.WEALTH.totemFails(player);
    }

    public static boolean silentToSculk(Entity entity) {
        return entity instanceof ServerPlayer player && Gems.PUFF.active(player)
                && Config.getBoolean("passives.puff.tier" + Gems.PUFF.tier(player) + ".sculk-immunity",
                        Gems.PUFF.tier(player) == 2);
    }

    public static void smelted(Player player, ItemStack stack, int count) {
        if (player instanceof ServerPlayer serverPlayer) {
            Gems.WEALTH.doubleScrap(serverPlayer, stack, count);
        }
    }
}
