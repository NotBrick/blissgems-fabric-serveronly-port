package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Enchants;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnvilMenu.class)
abstract class AnvilMenuMixin {
    @Inject(method = "createResult", at = @At("RETURN"))
    private void blissgems$limit(CallbackInfo info) {
        AnvilMenu menu = (AnvilMenu) (Object) this;
        Enchants.limit(menu.slots.get(2).getItem());
        menu.broadcastChanges();
    }
}
