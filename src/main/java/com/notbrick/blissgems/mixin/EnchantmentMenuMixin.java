package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Enchants;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnchantmentMenu.class)
abstract class EnchantmentMenuMixin {
    @Inject(method = "clickMenuButton", at = @At("RETURN"))
    private void blissgems$limit(Player player, int button, CallbackInfoReturnable<Boolean> info) {
        EnchantmentMenu menu = (EnchantmentMenu) (Object) this;
        if (info.getReturnValueZ()) {
            Enchants.limit(menu.slots.get(0).getItem());
            menu.broadcastChanges();
        }
    }
}
