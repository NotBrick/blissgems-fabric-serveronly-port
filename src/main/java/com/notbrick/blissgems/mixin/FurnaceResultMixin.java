package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Hooks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FurnaceResultSlot.class)
abstract class FurnaceResultMixin {
    @Shadow
    @Final
    private Player player;

    @Shadow
    private int removeCount;

    /** HEAD, before the method resets the count of items taken. */
    @Inject(method = "checkTakeAchievements", at = @At("HEAD"), require = 0)
    private void blissgems$doubleDebris(ItemStack stack, CallbackInfo info) {
        Hooks.smelted(player, stack, removeCount);
    }
}
