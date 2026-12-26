package com.notbrick.blissgems.mixin;

import com.notbrick.blissgems.Events;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
    private float blissgems$brokenBonus(float amount, ServerLevel level, DamageSource source) {
        return Events.damage((LivingEntity) (Object) this, source, amount);
    }
}
