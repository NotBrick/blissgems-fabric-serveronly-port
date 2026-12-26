package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

/** Click abilities. Only a gem in the main hand reacts; an offhand gem just gives passives. */
public final class Clicks {
    private static final Map<UUID, Long> LAST_RIGHT = new HashMap<>();
    private static final Map<UUID, Long> LAST_PUNCH = new HashMap<>();
    private static final Map<UUID, Long> LAST_ATTACK = new HashMap<>();
    private static final Map<UUID, Long> LAST_WARNING = new HashMap<>();

    static void register() {
        UseItemCallback.EVENT.register((player, level, hand) ->
                player instanceof ServerPlayer serverPlayer ? rightClick(serverPlayer, hand) : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                player instanceof ServerPlayer serverPlayer ? rightClick(serverPlayer, hand) : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer serverPlayer) {
                LAST_ATTACK.put(serverPlayer.getUUID(), now(serverPlayer));
            }
            return InteractionResult.PASS;
        });
    }

    static void leave(ServerPlayer player) {
        UUID id = player.getUUID();
        LAST_RIGHT.remove(id);
        LAST_PUNCH.remove(id);
        LAST_ATTACK.remove(id);
        LAST_WARNING.remove(id);
    }

    /** A dropped or refused drop swings the arm; that is not a left click. */
    static void ignoreSwing(ServerPlayer player) {
        LAST_ATTACK.put(player.getUUID(), now(player));
    }

    private static long now(ServerPlayer player) {
        return player.level().getGameTime();
    }

    private static boolean holdingGem(ServerPlayer player) {
        return GemItems.isGem(GemItems.idOf(player.getMainHandItem()));
    }

    private static InteractionResult rightClick(ServerPlayer player, InteractionHand hand) {
        if (player.isSpectator()) {
            return InteractionResult.PASS;
        }
        InteractionResult item = Items.use(player, hand);
        if (item != null) {
            return item;
        }
        if (hand != InteractionHand.MAIN_HAND || !holdingGem(player)) {
            return InteractionResult.PASS;
        }
        // Clicking a block can send both a block-use and an item-use packet.
        Long last = LAST_RIGHT.put(player.getUUID(), now(player));
        if (last == null || now(player) - last > 1) {
            trigger(player, player.isShiftKeyDown() ? "shift_right_click" : "right_click");
        }
        return InteractionResult.FAIL;
    }

    public static void leftClick(ServerPlayer player) {
        Long hit = LAST_ATTACK.get(player.getUUID());
        if (!player.isSpectator() && (hit == null || now(player) - hit > 1)) {
            Gems.RELICS.beam(player);
        }
        if (player.isSpectator() || !holdingGem(player)) {
            return;
        }
        long now = now(player);
        // Holding the button (mining) repeats the packet; only the first one counts.
        Long last = LAST_PUNCH.put(player.getUUID(), now);
        Long attack = LAST_ATTACK.get(player.getUUID());
        if ((last != null && now - last <= 5) || (attack != null && now - attack <= 1)) {
            return;
        }
        trigger(player, player.isShiftKeyDown() ? "shift_left_click" : "left_click");
    }

    /** True if the F key should not move the items. */
    public static boolean blocksSwap(ServerPlayer player) {
        if (Config.getBoolean("ability-bindings.offhand-swap", true)) {
            return false;
        }
        if (!holdingGem(player) && !GemItems.isGem(GemItems.idOf(player.getOffhandItem()))) {
            return false;
        }
        if (PlayerData.clickActivation(player)) {
            trigger(player, player.isShiftKeyDown() ? "shift_swap_hand" : "swap_hand");
        }
        return true;
    }

    static Map<String, String> bindings(ServerPlayer player) {
        Map<String, String> own = PlayerData.bindings(player);
        if (own != null) {
            return own;
        }
        boolean bedrock = player.getScoreboardName().startsWith(".");
        Map<String, String> map = new LinkedHashMap<>(
                Config.getStrings("ability-bindings." + (bedrock ? "bedrock-defaults" : "defaults")));
        if (map.isEmpty()) {
            map.put("right_click", "primary");
            map.put("shift_right_click", "secondary");
            map.put("swap_hand", "tertiary");
            map.put("shift_swap_hand", "quaternary");
        }
        if (Config.getBoolean("ability-bindings.offhand-swap", true)) {
            // F is busy moving the gem, so left click takes over its abilities.
            String swap = map.remove("swap_hand");
            String shiftSwap = map.remove("shift_swap_hand");
            if (swap != null) {
                map.put("left_click", swap);
            }
            if (shiftSwap != null) {
                map.put("shift_left_click", shiftSwap);
            }
        }
        return map;
    }

    private static void trigger(ServerPlayer player, String input) {
        String bound = bindings(player).get(input);
        Abilities.Slot slot = null;
        for (Abilities.Slot candidate : Abilities.Slot.values()) {
            if (candidate.name().equalsIgnoreCase(bound) || (candidate == Abilities.Slot.PRIMARY && "main".equalsIgnoreCase(bound))) {
                slot = candidate;
            }
        }
        if (slot == null) {
            return;
        }
        if (!PlayerData.clickActivation(player)) {
            long time = System.currentTimeMillis();
            if (time - LAST_WARNING.getOrDefault(player.getUUID(), 0L) >= 30_000L) {
                LAST_WARNING.put(player.getUUID(), time);
                Config.send(player, "click-activation-disabled");
            }
            return;
        }
        if (PlayerData.energy(player) <= 0) {
            Config.send(player, "ability-no-energy");
            return;
        }
        Abilities.use(player, slot);
    }
}
