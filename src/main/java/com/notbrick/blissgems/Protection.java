package com.notbrick.blissgems;

import java.util.Locale;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Keeps gems in their owner's inventory. Creative players are exempt. */
public final class Protection {
    static boolean enabled() {
        return Config.getBoolean("gems.prevent-drop", true);
    }

    static boolean singleGem() {
        return Config.getBoolean("gems.single-gem-only", true);
    }

    public static boolean isGemStack(ItemStack stack) {
        return GemItems.isGem(GemItems.idOf(stack));
    }

    static boolean hasGem(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (isGemStack(player.getInventory().getItem(i))) {
                return true;
            }
        }
        return isGemStack(player.containerMenu.getCarried());
    }

    /** Removes every gem after the first. */
    static void enforceOneGem(ServerPlayer player) {
        if (!singleGem()) {
            return;
        }
        boolean found = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (!isGemStack(player.getInventory().getItem(i))) {
                continue;
            }
            if (found) {
                BlissGems.LOG.info("Removed a duplicate gem from {}", player.getScoreboardName());
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
            found = true;
        }
    }

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // Covers every way an auto-enchanted item can end up on the ground.
            if (entity instanceof ItemEntity item) {
                Enchants.strip(level, item.getItem());
            }
            if (entity instanceof ItemEntity item && isGemStack(item.getItem())) {
                item.setUnlimitedLifetime();
                item.setPermanentlyInvulnerable(true);
            }
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            String type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
            boolean holder = type.contains("item_frame") || type.equals("armor_stand") || type.equals("allay");
            if (holder && player instanceof ServerPlayer serverPlayer) {
                Enchants.stripAll(serverPlayer);
            }
            return holder && blocksStash(player) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            String block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(hit.getBlockPos()).getBlock()).getPath();
            boolean stash = block.contains("composter") || block.contains("shelf") || block.contains("decorated_pot");
            if (stash && player instanceof ServerPlayer serverPlayer) {
                Enchants.stripAll(serverPlayer);
            }
            return stash && blocksStash(player) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
    }

    private static boolean blocksStash(net.minecraft.world.entity.player.Player player) {
        return enabled() && !player.isCreative()
                && (isGemStack(player.getMainHandItem()) || isGemStack(player.getOffhandItem()));
    }

    public static boolean blocksPickup(ServerPlayer player, ItemStack stack) {
        return singleGem() && !player.isCreative() && isGemStack(stack) && hasGem(player);
    }

    /** Q and Ctrl+Q outside the inventory. True if the drop must not happen. */
    public static boolean blocksDrop(ServerPlayer player) {
        if (!enabled() || player.isCreative() || !isGemStack(player.getMainHandItem())) {
            return false;
        }
        Clicks.ignoreSwing(player);
        deny(player, "cannot-drop-gem", "\u00a7c\u00a7lYou cannot drop your gem!");
        return true;
    }

    /** True if this inventory click would move a gem out, or bring in a second one. */
    public static boolean blocksClick(AbstractContainerMenu menu, int slotId, int button,
                                      ContainerInput input, ServerPlayer player) {
        if (player.isCreative()) {
            return false;
        }
        ItemStack carried = menu.getCarried();
        Slot slot = slotId >= 0 && slotId < menu.slots.size() ? menu.slots.get(slotId) : null;
        ItemStack clicked = slot != null ? slot.getItem() : ItemStack.EMPTY;
        boolean own = slot != null && slot.container instanceof Inventory;
        ItemStack swapped = input == ContainerInput.SWAP && button >= 0
                && button < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(button) : ItemStack.EMPTY;

        if (enabled()) {
            boolean outside = slotId == -999 && input == ContainerInput.PICKUP && isGemStack(carried);
            boolean thrown = input == ContainerInput.THROW && isGemStack(clicked);
            boolean placed = slot != null && !own && (isGemStack(carried) || isGemStack(swapped));
            boolean shifted = own && input == ContainerInput.QUICK_MOVE && menu != player.inventoryMenu
                    && isGemStack(clicked);
            boolean bundled = isGemStack(carried) && clicked.has(DataComponents.BUNDLE_CONTENTS)
                    || isGemStack(clicked) && carried.has(DataComponents.BUNDLE_CONTENTS);
            if (outside || thrown || placed || shifted || bundled) {
                deny(player, bundled ? "cannot-store-gem-bundle" : "cannot-drop-gem",
                        "\u00a7c\u00a7lYou cannot move your gem out of your inventory!");
                return true;
            }
        }
        boolean taking = slot != null && !own && isGemStack(clicked)
                && input.name().toUpperCase(Locale.ROOT).matches("PICKUP|QUICK_MOVE|SWAP");
        if (singleGem() && taking && hasGem(player)) {
            deny(player, "already-have-gem", "\u00a7c\u00a7lYou can only carry one gem!");
            return true;
        }
        return false;
    }

    private static void deny(ServerPlayer player, String key, String fallback) {
        if (!Config.send(player, key)) {
            Abilities.tell(player, fallback);
        }
    }
}
