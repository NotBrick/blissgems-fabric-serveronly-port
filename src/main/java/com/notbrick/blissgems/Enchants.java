package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

/** Gem auto-enchants on the held item, and the anvil and enchanting table limits. */
public final class Enchants {
    /** Custom data keys holding the level the item had before the gem raised it. */
    private static final String ORIGINAL = "blissgems:ae_";

    public static void tick(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack != held) {
                strip(player.level(), stack);
            }
        }
        Map<String, Integer> wanted = wanted(player, held);
        CustomData data = held.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data != null ? data.copyTag() : new CompoundTag();
        // Gem lost, swapped or drained: take the old enchants off before adding new ones.
        for (String key : new ArrayList<>(tag.keySet())) {
            if (key.startsWith(ORIGINAL) && !wanted.containsKey(key.substring(ORIGINAL.length()))) {
                strip(player.level(), held);
                return;
            }
        }
        wanted.forEach((name, level) -> {
            Holder<Enchantment> enchantment = find(player.level(), name);
            if (enchantment == null) {
                return;
            }
            int current = EnchantmentHelper.getItemEnchantmentLevel(enchantment, held);
            if (current >= level) {
                return;
            }
            CustomData old = held.get(DataComponents.CUSTOM_DATA);
            CompoundTag next = old != null ? old.copyTag() : new CompoundTag();
            if (!next.contains(ORIGINAL + name)) {
                next.putInt(ORIGINAL + name, current);
                held.set(DataComponents.CUSTOM_DATA, CustomData.of(next));
            }
            held.enchant(enchantment, level);
        });
    }

    public static void stripAll(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            strip(player.level(), player.getInventory().getItem(i));
        }
    }

    /** Puts back whatever levels the item had before. */
    static void strip(Level level, ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return;
        }
        CompoundTag tag = data.copyTag();
        boolean changed = false;
        for (String key : new ArrayList<>(tag.keySet())) {
            if (!key.startsWith(ORIGINAL)) {
                continue;
            }
            Holder<Enchantment> enchantment = find(level, key.substring(ORIGINAL.length()));
            int original = tag.getIntOr(key, 0);
            if (enchantment != null) {
                EnchantmentHelper.updateEnchantments(stack, enchantments -> enchantments.set(enchantment, original));
            }
            tag.remove(key);
            changed = true;
        }
        if (!changed) {
            return;
        }
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    private static Holder<Enchantment> find(Level level, String name) {
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .get(ResourceKey.create(Registries.ENCHANTMENT, Identifier.withDefaultNamespace(name)))
                .orElse(null);
    }

    private static Map<String, Integer> wanted(ServerPlayer player, ItemStack item) {
        Map<String, Integer> result = new LinkedHashMap<>();
        String gem = GemItems.activeGem(player);
        if (gem.isEmpty() || item.isEmpty() || Protection.isGemStack(item)
                || !Config.getBoolean("auto-enchant.enabled", true) || PlayerData.energy(player) < 1) {
            return result;
        }
        String type = GemItems.type(gem);
        boolean tier2 = gem.endsWith("_t2");
        if (!tier2 && !type.equals("strength") && !Config.getBoolean("auto-enchant.tier1-enabled", true)) {
            return result;
        }
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).getPath();
        boolean sword = id.endsWith("_sword");
        boolean axe = id.endsWith("_axe");
        boolean pickaxe = id.endsWith("_pickaxe");
        boolean shovel = id.endsWith("_shovel");
        boolean tool = axe || pickaxe || shovel || id.endsWith("_hoe");
        boolean weapon = sword || axe || id.equals("bow") || id.equals("crossbow") || id.equals("trident")
                || id.equals("mace");
        boolean boots = id.endsWith("_boots");
        boolean armor = boots || id.endsWith("_helmet") || id.endsWith("_chestplate") || id.endsWith("_leggings");
        switch (type) {
            case "speed" -> add(result, "speed.efficiency", tool, "efficiency", tier2 ? 5 : 3);
            case "wealth" -> {
                add(result, "wealth.fortune", pickaxe || shovel || axe, "fortune", tier2 ? 3 : 2);
                add(result, "wealth.looting", sword, "looting", tier2 ? 3 : 2);
                add(result, "wealth.mending", tool || weapon || armor, "mending", 1);
            }
            case "fire" -> {
                add(result, "fire.flame", id.equals("bow"), "flame", 1);
                add(result, "fire.fire-aspect", sword, "fire_aspect", tier2 ? 2 : 1);
            }
            case "puff" -> {
                add(result, "puff.feather-falling", boots, "feather_falling", tier2 ? 4 : 2);
                add(result, "puff.power", id.equals("bow"), "power", tier2 ? 5 : 3);
                add(result, "puff.punch", id.equals("bow"), "punch", tier2 ? 2 : 1);
            }
            case "strength" -> add(result, "strength.sharpness", sword || axe, "sharpness", tier2 ? 5 : 2);
            case "life" -> add(result, "life.unbreaking", tool || weapon || armor, "unbreaking", tier2 ? 3 : 2);
            default -> { }
        }
        return result;
    }

    private static void add(Map<String, Integer> to, String option, boolean applies, String name, int level) {
        if (applies && Config.getBoolean("auto-enchant." + option, true)) {
            to.put(name, level);
        }
    }

    /** Caps an anvil or enchanting table result. */
    public static void limit(ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        boolean limitedMace = GemItems.idOf(stack).equals("mace_limited");
        boolean enabled = Config.getBoolean("enchant-limiter.enabled", true);
        Map<String, String> limits = Config.getStrings("enchant-limiter.limits");
        EnchantmentHelper.updateEnchantments(stack, enchantments -> {
            for (Holder<Enchantment> holder : List.copyOf(enchantments.keySet())) {
                String name = holder.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
                int max = enabled && limits.containsKey(name) ? Integer.parseInt(limits.get(name)) : -1;
                if (limitedMace && (name.equals("breach") || name.equals("wind_burst"))) {
                    max = 0;
                } else if (limitedMace && name.equals("density")) {
                    max = max < 0 ? 2 : Math.min(max, 2);
                }
                if (max >= 0 && enchantments.getLevel(holder) > max) {
                    enchantments.set(holder, max);
                }
            }
        });
    }
}
