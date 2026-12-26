package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.component.DataComponents;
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
    private static long now;

    static void register() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || !immobile(serverPlayer)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = player.getItemInHand(hand);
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

    static boolean frozen(ServerPlayer player) {
        return FROZEN.getOrDefault(player.getUUID(), 0L) > now;
    }

    static boolean immobile(ServerPlayer player) {
        return STUNNED.getOrDefault(player.getUUID(), 0L) > now || frozen(player);
    }

    /** Once a server tick. */
    static void tick() {
        now++;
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
        STUNNED.remove(player.getUUID());
        FROZEN.remove(player.getUUID());
        PINNED.remove(player.getUUID());
    }

    static void clear() {
        STUNNED.clear();
        FROZEN.clear();
        PINNED.clear();
    }
}
