package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Clicks;
import com.notbrick.blissgems.Protection;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;

    /** Left click. TAIL is only reached on the server thread. */
    @Inject(method = "handlePunch", at = @At("TAIL"))
    private void blissgems$leftClick(ServerboundPunchPacket packet, CallbackInfo info) {
        Clicks.leftClick(player);
    }

    /** Q and Ctrl+Q. */
    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void blissgems$drop(ServerboundPlayerActionPacket packet, CallbackInfo info) {
        if (player.level().getServer().isSameThread()
                && (packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ITEM
                        || packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS)
                && Protection.blocksDrop(player)) {
            player.inventoryMenu.sendAllDataToRemote();
            info.cancel();
        }
    }

    /** F key. HEAD also runs on the network thread first, so skip that pass. */
    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void blissgems$swapHands(ServerboundPlayerActionPacket packet, CallbackInfo info) {
        if (player.level().getServer().isSameThread()
                && packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND
                && Clicks.blocksSwap(player)) {
            info.cancel();
        }
    }
}
