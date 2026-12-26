package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Enchants;
import com.notbrick.blissgems.Protection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class AbstractContainerMenuMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void blissgems$protect(int slotId, int button, ContainerInput input, Player player, CallbackInfo info) {
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        // Before anything moves, so auto-enchants never leave with the item.
        if (player instanceof ServerPlayer serverPlayer) {
            Enchants.stripAll(serverPlayer);
        }
        if (player instanceof ServerPlayer serverPlayer
                && Protection.blocksClick(menu, slotId, button, input, serverPlayer)) {
            // The client has already guessed the result, so send it the real contents.
            menu.sendAllDataToRemote();
            info.cancel();
        }
    }
}
