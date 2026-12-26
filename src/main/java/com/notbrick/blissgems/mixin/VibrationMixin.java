package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Hooks;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class VibrationMixin {
    @Inject(method = "dampensVibrations", at = @At("HEAD"), cancellable = true, require = 0)
    private void blissgems$sculkImmunity(CallbackInfoReturnable<Boolean> info) {
        if (Hooks.silentToSculk((Entity) (Object) this)) {
            info.setReturnValue(true);
        }
    }
}
