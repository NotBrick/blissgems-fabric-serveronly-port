package com.notbrick.blissgems.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The immunity frames left after a hit, which Static Burst checks before spending its charge. */
@Mixin(Entity.class)
public interface EntityAccessor {
    @Accessor("invulnerableTime")
    int blissgems$invulnerableTime();
}
