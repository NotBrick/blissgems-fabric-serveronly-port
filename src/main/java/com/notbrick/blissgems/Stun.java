package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The plugin's two kinds of immobilising. Stunned (Flux): no double jump, no pearls, only golden apples.
 * Frozen (Speed): also pinned in place, and no attacking, building or breaking.
 */
final class Stun {
    private static final Map<UUID, Long> STUNNED = new HashMap<>();
    private static final Map<UUID, Long> FROZEN = new HashMap<>();
    private static final Map<UUID, Vec3> PINNED = new HashMap<>();
    private static final Map<LivingEntity, Long> GROUNDED = new HashMap<>();
    private static final Identifier GROUND = Identifier.fromNamespaceAndPath("blissgems", "grounded");
    private static long now;

    static void register() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || !immobile(serverPlayer)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
            // Riptide and wind charges would launch a grounded player.
            if (grounded(serverPlayer) && (stack.is(Items.TRIDENT) || stack.is(Items.WIND_CHARGE))) {
                return InteractionResult.FAIL;
            }
            if (stack.is(Items.ENDER_PEARL) || stack.is(Items.CHORUS_FRUIT)) {
                Config.send(serverPlayer, "cannot-use-while-stunned", "item",
                        stack.is(Items.ENDER_PEARL) ? "ender pearls" : "chorus fruit");
                return InteractionResult.FAIL;
            }
            if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
                return InteractionResult.PASS;
            }
            if (stack.has(DataComponents.CONSUMABLE) || stack.is(Items.SPLASH_POTION)
                    || stack.is(Items.LINGERING_POTION)) {
                Config.send(serverPlayer, "can-only-eat-golden-apple-stunned");
                return InteractionResult.FAIL;
            }
            return frozen(serverPlayer) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer serverPlayer && frozen(serverPlayer)) {
                Fx.tell(serverPlayer, "\u00a7c\u00a7lYou cannot attack while frozen!");
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                player instanceof ServerPlayer serverPlayer && frozen(serverPlayer)
                        ? InteractionResult.FAIL : InteractionResult.PASS);
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !(player instanceof ServerPlayer serverPlayer && frozen(serverPlayer)));
    }

    static void stun(ServerPlayer player, int seconds) {
        STUNNED.merge(player.getUUID(), now + seconds * 20L, Math::max);
    }

    static void freeze(ServerPlayer player, int seconds) {
        FROZEN.merge(player.getUUID(), now + seconds * 20L, Math::max);
        PINNED.put(player.getUUID(), player.position());
    }

    /**
     * No walking, jumping, gliding or double jumping. The speed and jump attributes are synced to the client,
     * so this holds without a client mod. Potion slowness alone still lets a player jump around.
     */
    static void ground(LivingEntity target, int seconds) {
        if (target instanceof ServerPlayer player) {
            stun(player, seconds);
            player.stopRiding();
        }
        GROUNDED.merge(target, now + seconds * 20L, Math::max);
        root(target, Attributes.MOVEMENT_SPEED);
        root(target, Attributes.FLYING_SPEED);
        root(target, Attributes.JUMP_STRENGTH);
        // Anyone caught in the air is pulled down.
        Fx.velocity(target, new Vec3(0, -1, 0));
    }

    static boolean grounded(ServerPlayer player) {
        return GROUNDED.containsKey(player);
    }

    private static void root(LivingEntity target, Holder<Attribute> attribute) {
        AttributeInstance instance = target.getAttribute(attribute);
        if (instance != null) {
            instance.removeModifier(GROUND);
            instance.addTransientModifier(
                    new AttributeModifier(GROUND, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void release(LivingEntity target) {
        for (Holder<Attribute> attribute : java.util.List.of(
                Attributes.MOVEMENT_SPEED, Attributes.FLYING_SPEED, Attributes.JUMP_STRENGTH)) {
            AttributeInstance instance = target.getAttribute(attribute);
            if (instance != null) {
                instance.removeModifier(GROUND);
            }
        }
    }

    static boolean frozen(ServerPlayer player) {
        return FROZEN.getOrDefault(player.getUUID(), 0L) > now;
    }

    static boolean immobile(ServerPlayer player) {
        return STUNNED.getOrDefault(player.getUUID(), 0L) > now || frozen(player);
    }

    /** Once a server tick. */
    static void tick() {
        now++;
        GROUNDED.entrySet().removeIf(entry -> {
            LivingEntity target = entry.getKey();
            if (entry.getValue() <= now || target.isRemoved() || !target.isAlive()) {
                release(target);
                return true;
            }
            // Jump Boost adds to the jump on top of the attribute.
            BuiltInRegistries.MOB_EFFECT.get(Identifier.withDefaultNamespace("jump_boost"))
                    .ifPresent(target::removeEffect);
            if (target instanceof ServerPlayer player && player.isFallFlying()) {
                player.stopFallFlying();
            }
            return false;
        });
    }

    static void tick(ServerPlayer player) {
        if (!frozen(player)) {
            PINNED.remove(player.getUUID());
            return;
        }
        Vec3 pin = PINNED.get(player.getUUID());
        if (pin != null && player.position().distanceToSqr(pin) > 0.01) {
            Fx.teleport(player, Fx.level(player), pin);
        }
        Fx.velocity(player, Vec3.ZERO);
    }

    static void leave(ServerPlayer player) {
        if (GROUNDED.remove(player) != null) {
            release(player);
        }
        STUNNED.remove(player.getUUID());
        FROZEN.remove(player.getUUID());
        PINNED.remove(player.getUUID());
    }

    static void clear() {
        GROUNDED.keySet().forEach(Stun::release);
        GROUNDED.clear();
        STUNNED.clear();
        FROZEN.clear();
        PINNED.clear();
    }
}
