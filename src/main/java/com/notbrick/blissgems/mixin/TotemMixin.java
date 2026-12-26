package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Hooks;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class TotemMixin {
    @Inject(method = "checkTotemDeathProtection", at = @At("HEAD"), cancellable = true, require = 0)
    private void blissgems$unfortunateTotem(DamageSource source, CallbackInfoReturnable<Boolean> info) {
        if (Hooks.totemFails((LivingEntity) (Object) this)) {
            info.setReturnValue(false);
        }
    }
}
