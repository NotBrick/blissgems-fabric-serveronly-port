package dev.xoperr.blissgems;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** Port of ItemOwnershipListener: unstackable items remember who first carried them. */
final class Ownership {
    private static final String ID = "blissgems:owner";
    private static final String NAME = "blissgems:owner_name";
    private static final String PREFIX = "Owner: ";

    static void stamp(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty() || stack.getMaxStackSize() != 1 || !read(stack, ID).isEmpty()) {
                continue;
            }
            set(stack, player.getStringUUID(), player.getScoreboardName());
            List<Component> lore = new ArrayList<>(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
            addLine(stack, lore);
            stack.set(DataComponents.LORE, new ItemLore(lore));
        }
    }

    static UUID owner(ItemStack stack) {
        String value = read(stack, ID);
        try {
            return value.isEmpty() ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String ownerName(ItemStack stack) {
        return read(stack, NAME);
    }

    static void copy(ItemStack from, ItemStack to) {
        set(to, read(from, ID), read(from, NAME));
        List<Component> lore = new ArrayList<>(to.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        addLine(to, lore);
        to.set(DataComponents.LORE, new ItemLore(lore));
    }

    /** Adds the owner line to lore that is about to be set on this stack, if it is wanted and missing. */
    static void addLine(ItemStack stack, List<Component> lore) {
        String name = read(stack, NAME);
        if (name.isEmpty() || !Config.getBoolean("items.owner-lore", true)
                || lore.stream().anyMatch(line -> line.getString().contains(PREFIX))) {
            return;
        }
        lore.add(Text.legacy("\u00a77" + PREFIX + "\u00a7e" + name, null).withStyle(style -> style.withItalic(false)));
    }

    private static void set(ItemStack stack, String id, String name) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString(ID, id);
            tag.putString(NAME, name);
        });
    }

    private static String read(ItemStack stack, String key) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(key, "");
    }
}
