package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Protection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ItemEntityMixin {
    /** No picking up a second gem. */
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void blissgems$oneGem(Player player, CallbackInfo info) {
        ItemEntity item = (ItemEntity) (Object) this;
        if (player instanceof ServerPlayer serverPlayer && Protection.blocksPickup(serverPlayer, item.getItem())) {
            info.cancel();
        }
    }
}
