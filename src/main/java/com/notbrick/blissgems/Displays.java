package com.notbrick.blissgems;

import com.mojang.math.Transformation;
import com.notbrick.blissgems.mixin.DisplayInvoker;
import com.notbrick.blissgems.mixin.ItemDisplayInvoker;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Temporary floating items. They are tracked so none outlive the server. */
final class Displays {
    private static final Set<Entity> LIVE = new HashSet<>();

    static Entity spawn(ServerLevel level, Vec3 at, ItemStack item, float scale) {
        Entity entity = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("item_display"))
                .create(level, EntitySpawnReason.TRIGGERED);
        if (!(entity instanceof Display.ItemDisplay display)) {
            return null;
        }
        entity.setPos(at.x, at.y, at.z);
        ((ItemDisplayInvoker) display).blissgems$setItemStack(item);
        transform(entity, new Quaternionf(), scale);
        entity.addTag("blissgems_temp");
        LIVE.add(entity);
        level.addFreshEntity(entity);
        return entity;
    }

    /** Tracks another temporary entity, so a crash or unload cannot leave it behind. */
    static void track(Entity entity) {
        entity.addTag("blissgems_temp");
        LIVE.add(entity);
    }

    static void transform(Entity display, Quaternionf rotation, float scale) {
        ((DisplayInvoker) display).blissgems$setTransformation(new Transformation(
                new Vector3f(), rotation, new Vector3f(scale, scale, scale), new Quaternionf()));
    }

    static void remove(Entity display) {
        if (display != null) {
            LIVE.remove(display);
            display.discard();
        }
    }

    /** True for a display left behind by a crash. */
    static boolean isStale(Entity entity) {
        return entity.entityTags().contains("blissgems_temp") && !LIVE.contains(entity);
    }

    static void clear() {
        LIVE.forEach(Entity::discard);
        LIVE.clear();
    }
}
