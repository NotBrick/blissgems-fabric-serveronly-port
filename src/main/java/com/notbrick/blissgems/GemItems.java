package com.notbrick.blissgems;

import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.HolderLookup;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.InputStream;
import org.yaml.snakeyaml.Yaml;
import net.fabricmc.loader.api.FabricLoader;
import java.util.UUID;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

/** Custom items. Base item and custom_model_data numbers match the plugin, for the resource pack. */
final class GemItems {
    record Effect(String id, int level, int seconds) {}

    record Definition(String item, int model, String name, List<String> lore, Map<String, Integer> enchantments,
                      int durability, double bonusDamage, int hitCooldown, List<Effect> hitEffects,
                      List<Effect> heldEffects, Map<String, Integer> enchantLimits) {
        /** Changes when the name or lore does, so existing items can be told to update. */
        int look() {
            return (name + lore).hashCode();
        }

        int powers() {
            return (enchantments.toString() + durability).hashCode();
        }
    }

    private static final String ID_KEY = "blissgems:item_id";
    private static final String SEASON_KEY = "blissgems:season";
    private static final String LOOK_KEY = "blissgems:look";
    private static final String POWERS_KEY = "blissgems:powers";
    private static final String ENCHANTED_KEY = "blissgems:enchanted";
    private static Map<String, Definition> definitions = new LinkedHashMap<>();

    /** The bundled items.yml, with config/blissgems/items.yml laid over it key by key. */
    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("blissgems").resolve("items.yml");
        try (InputStream bundled = GemItems.class.getResourceAsStream("/items.yml")) {
            byte[] bytes = bundled.readAllBytes();
            Map<String, Map<String, Object>> items = new Yaml().load(new String(bytes, StandardCharsets.UTF_8));
            try {
                if (!Files.exists(file)) {
                    Files.createDirectories(file.getParent());
                    Files.write(file, bytes);
                }
                Map<String, Map<String, Object>> own = new Yaml().load(Files.readString(file));
                if (own != null) {
                    own.forEach((id, values) -> items.computeIfAbsent(id, unused -> new LinkedHashMap<>())
                            .putAll(values));
                }
                definitions = parse(items);
            } catch (IOException | RuntimeException e) {
                BlissGems.LOG.error("Could not load {}, keeping the previous items", file, e);
                if (definitions.isEmpty()) {
                    definitions = parse(new Yaml().load(new String(bytes, StandardCharsets.UTF_8)));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not load items.yml", e);
        }
    }

    private static Map<String, Definition> parse(Map<String, Map<String, Object>> items) {
        Map<String, Definition> result = new LinkedHashMap<>();
        items.forEach((id, v) -> {
            List<String> lore = new java.util.ArrayList<>();
            if (v.get("lore") instanceof List<?> lines) {
                lines.forEach(line -> lore.add(colour(String.valueOf(line))));
            }
            result.put(id, new Definition(String.valueOf(v.getOrDefault("item", "paper")),
                    (int) number(v.get("model"), 0), colour(String.valueOf(v.getOrDefault("name", id))), lore,
                    levels(v.get("enchantments")), (int) number(v.get("durability"), 0),
                    number(v.get("bonus-damage"), 0), (int) number(v.get("hit-cooldown-seconds"), 0),
                    effects(v.get("hit-effects")), effects(v.get("held-effects")),
                    levels(v.get("enchant-limits"))));
        });
        return result;
    }

    private static String colour(String value) {
        return value.replaceAll("&(?=[0-9a-fk-or])", "\u00a7");
    }

    private static double number(Object value, double fallback) {
        return value instanceof Number n ? n.doubleValue() : fallback;
    }

    private static Map<String, Integer> levels(Object value) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, level) -> result.put(String.valueOf(key), (int) number(level, 0)));
        }
        return result;
    }

    private static List<Effect> effects(Object value) {
        List<Effect> result = new java.util.ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> map && map.get("effect") != null) {
                    result.add(new Effect(String.valueOf(map.get("effect")), (int) number(map.get("level"), 1),
                            (int) number(map.get("seconds"), 3)));
                }
            }
        }
        return result;
    }

    static Definition definition(String id) {
        return definitions.get(id);
    }

    /** Puts an item's configured enchantments and durability on it, and keeps its name and lore current. */
    private static void sync(ServerPlayer player, ItemStack stack, String id, Definition def, int energy) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data.copyTag();
        boolean look = tag.getIntOr(LOOK_KEY, 0) != def.look();
        boolean powers = tag.getIntOr(POWERS_KEY, 0) != def.powers();
        if (!look && !powers) {
            return;
        }
        // Items from before this has no record: leave their name alone the first time.
        if (look && tag.contains(LOOK_KEY)) {
            stack.set(DataComponents.CUSTOM_NAME, text(def.name()));
            List<Component> charges = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                    .filter(line -> line.getString().startsWith("\u00a77Charges: ")).toList();
            stack.remove(DataComponents.CUSTOM_MODEL_DATA);
            applyState(stack, id, def, energy);
            if (!charges.isEmpty()) {
                List<Component> lore = new java.util.ArrayList<>(
                        stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
                lore.addAll(charges);
                stack.set(DataComponents.LORE, new ItemLore(lore));
            }
        }
        if (powers) {
            var registry = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            // Take off the ones a previous version of the config added.
            for (String name : tag.getStringOr(ENCHANTED_KEY, "").split(",")) {
                if (!name.isEmpty() && !def.enchantments().containsKey(name)) {
                    enchant(registry, stack, name, 0);
                }
            }
            def.enchantments().forEach((name, level) -> {
                enchant(registry, stack, name, level);
                // So a gem auto-enchant wearing off restores this level and not the old one.
                if (tag.contains("blissgems:ae_" + name)) {
                    tag.putInt("blissgems:ae_" + name, level);
                }
            });
            tag.putString(ENCHANTED_KEY, String.join(",", def.enchantments().keySet()));
            if (def.durability() > 0 && stack.has(DataComponents.MAX_DAMAGE)) {
                stack.set(DataComponents.MAX_DAMAGE, def.durability());
            }
        }
        tag.putInt(LOOK_KEY, def.look());
        tag.putInt(POWERS_KEY, def.powers());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static void enchant(HolderLookup.RegistryLookup<Enchantment> registry, ItemStack stack, String name,
                                int level) {
        registry.get(ResourceKey.create(Registries.ENCHANTMENT, Identifier.withDefaultNamespace(name)))
                .ifPresent(holder -> EnchantmentHelper.updateEnchantments(stack,
                        enchantments -> enchantments.set(holder, level)));
    }

    static Set<String> ids() {
        return definitions.keySet();
    }

    static ItemStack create(String id, int energy) {
        Definition def = definitions.get(id);
        if (def == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(def.item()));
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString(ID_KEY, id);
        tag.putInt(LOOK_KEY, def.look());
        if (isGem(id) && PlayerData.season() > 0) {
            tag.putInt(SEASON_KEY, PlayerData.season());
        }
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, text(def.name()));
        applyState(stack, id, def, energy);
        return stack;
    }

    /** "puff_gem_t2" gives "puff". */
    static String type(String id) {
        int end = id.indexOf("_gem_t");
        return end < 0 ? "" : id.substring(0, end);
    }

    static String displayName(String type) {
        return Character.toUpperCase(type.charAt(0)) + type.substring(1) + " Gem";
    }

    /** Swaps the gem the player is using for another one, in the same slot. */
    static boolean replace(ServerPlayer player, String newId) {
        String current = activeGem(player);
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (!current.isEmpty() && idOf(player.getInventory().getItem(i)).equals(current)) {
                ItemStack next = create(newId, PlayerData.energy(player));
                if (next.isEmpty()) {
                    return false;
                }
                player.getInventory().setItem(i, next);
                return true;
            }
        }
        return false;
    }

    /** The item in data pack recipe form, or null if the id is unknown. */
    static Map<String, Object> recipeResult(String id) {
        Definition def = definitions.get(id);
        if (def == null) {
            return null;
        }
        Map<String, Object> components = new LinkedHashMap<>();
        components.put("minecraft:custom_data", Map.of(ID_KEY, id, LOOK_KEY, def.look()));
        components.put("minecraft:custom_name", Map.of("text", def.name(), "italic", false));
        components.put("minecraft:custom_model_data", Map.of("floats", List.of(def.model())));
        components.put("minecraft:lore",
                def.lore().stream().map(line -> Map.of("text", line, "italic", false)).toList());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", "minecraft:" + def.item());
        result.put("components", components);
        return result;
    }

    static String idOf(ItemStack stack) {
        // Most stacks have no custom data: skip the tag copy for those.
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(ID_KEY, "");
    }

    /** Tier of the Puff gem in this stack, or 0. */
    static int puffTier(ItemStack stack) {
        String id = idOf(stack);
        return id.equals("puff_gem_t2") ? 2 : id.equals("puff_gem_t1") ? 1 : 0;
    }

    static boolean isGem(String id) {
        return id.contains("_gem_t");
    }

    /** The gem the player is using: main hand first, then offhand, then the rest of the inventory. */
    static String activeGem(ServerPlayer player) {
        String id = idOf(player.getMainHandItem());
        if (isGem(id)) {
            return id;
        }
        id = idOf(player.getOffhandItem());
        if (isGem(id)) {
            return id;
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            id = idOf(player.getInventory().getItem(i));
            if (isGem(id)) {
                return id;
            }
        }
        return "";
    }

    /** A gem made before the last /bliss smp stop. */
    static boolean isOldGem(ItemStack stack) {
        if (PlayerData.season() == 0 || !isGem(idOf(stack))) {
            return false;
        }
        return stack.get(DataComponents.CUSTOM_DATA).copyTag().getIntOr(SEASON_KEY, 0) < PlayerData.season();
    }

    /** Clears old gems from the inventory, the cursor and the ender chest. */
    static void removeOldGems(ServerPlayer player) {
        for (net.minecraft.world.Container container : List.of(player.getInventory(), player.getEnderChestInventory())) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                if (isOldGem(container.getItem(i))) {
                    container.setItem(i, ItemStack.EMPTY);
                }
            }
        }
        if (isOldGem(player.containerMenu.getCarried())) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
    }

    /** Updates gem textures and lore after energy changes. */
    static void refresh(ServerPlayer player) {
        int energy = PlayerData.energy(player);
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String id = idOf(stack);
            // One taken out of a chest after an SMP stop.
            if (isOldGem(stack)) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
                continue;
            }
            Definition def = definitions.get(id);
            if (def != null && isGem(id)) {
                // Gems made before they became nautilus shells are swapped in place.
                if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals(def.item())) {
                    ItemStack converted = create(id, energy);
                    String owner = Ownership.ownerName(stack);
                    if (!owner.isEmpty()) {
                        Ownership.copy(stack, converted);
                    }
                    player.getInventory().setItem(i, converted);
                    continue;
                }
                applyState(stack, id, def, energy);
            }
            if (def != null) {
                sync(player, stack, id, def, energy);
            }
        }
    }

    private static void applyState(ItemStack stack, String id, Definition def, int energy) {
        boolean gem = isGem(id) && !id.startsWith("gold_gem");
        int model = def.model();
        if (gem) {
            model += energy <= 2 ? 0 : energy <= 5 ? 20 : energy <= 8 ? 30 : 40;
        }
        CustomModelData modelData =
                new CustomModelData(List.of((float) model), List.of(), List.of(), List.of());
        // The model number changes with every energy step that changes the look or lore, except 6-10.
        if (modelData.equals(stack.get(DataComponents.CUSTOM_MODEL_DATA)) && !(gem && energy > 5)) {
            return;
        }
        stack.set(DataComponents.CUSTOM_MODEL_DATA, modelData);

        List<Component> lore = new java.util.ArrayList<>(def.lore().stream().map(GemItems::text).toList());
        if (gem && energy > 5) {
            lore.add(text(""));
            lore.add(text("\u00a75\u272e \u00a7d\u00a7lPristine \u00a75+" + Math.min(5, energy - 5)));
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        } else {
            stack.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
        }
        Ownership.addLine(stack, lore);
        stack.set(DataComponents.LORE, new ItemLore(lore));
    }

    /**
     * Port of OraxenGemFixer: rebuilds this mod's items from their current definitions, including ones the Paper
     * plugin made (their id is under PublicBukkitValues). Returns how many stacks changed.
     */
    static int fix(ServerPlayer player) {
        int fixed = 0;
        int energy = PlayerData.energy(player);
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) {
                continue;
            }
            CompoundTag tag = data.copyTag();
            CompoundTag paper = tag.getCompoundOrEmpty("PublicBukkitValues").copy();
            String id = tag.getStringOr(ID_KEY, paper.getStringOr(ID_KEY, ""));
            Definition def = definitions.get(id);
            if (def == null) {
                continue;
            }
            ItemStack fresh = create(id, energy);
            fresh.setCount(stack.getCount());

            tag.putString(ID_KEY, id);
            UUID owner = null;
            try {
                owner = UUID.fromString(paper.getStringOr("blissgems:item_owner", ""));
            } catch (IllegalArgumentException ignored) {
                // No owner from the plugin.
            }
            if (owner != null && tag.getStringOr(Ownership.ID, "").isEmpty()) {
                tag.putString(Ownership.ID, owner.toString());
                String name = PlayerData.name(owner);
                tag.putString(Ownership.NAME, name != null ? name : "unknown");
            }
            int maxCharges = Config.getInt("upgrader.charges", 3);
            int charges = tag.getIntOr("blissgems:charges", id.equals("gem_upgrader") ? loreCharges(stack) : -1);
            if (charges > 0) {
                tag.putInt("blissgems:charges", charges);
            }
            // Drop the plugin's own keys, leaving anything other plugins stored.
            for (String key : List.copyOf(paper.keySet())) {
                if (key.startsWith("blissgems:")) {
                    paper.remove(key);
                }
            }
            if (paper.isEmpty()) {
                tag.remove("PublicBukkitValues");
            } else {
                tag.put("PublicBukkitValues", paper);
            }
            fresh.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

            // Rebuild the lore now that the owner is known.
            fresh.remove(DataComponents.CUSTOM_MODEL_DATA);
            applyState(fresh, id, def, energy);
            if (charges > 0 && charges < maxCharges) {
                List<Component> lore = new java.util.ArrayList<>(
                        fresh.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
                lore.add(text("\u00a77Charges: \u00a7e" + charges + "\u00a77/\u00a7e" + maxCharges));
                fresh.set(DataComponents.LORE, new ItemLore(lore));
            }
            var enchantments = stack.get(DataComponents.ENCHANTMENTS);
            if (enchantments != null && !enchantments.isEmpty()) {
                fresh.set(DataComponents.ENCHANTMENTS, enchantments);
            }
            if (stack.getItem() == fresh.getItem()) {
                if (stack.has(DataComponents.MAX_DAMAGE)) {
                    fresh.set(DataComponents.MAX_DAMAGE, stack.get(DataComponents.MAX_DAMAGE));
                }
                if (stack.has(DataComponents.DAMAGE)) {
                    fresh.set(DataComponents.DAMAGE, stack.get(DataComponents.DAMAGE));
                }
            }
            if (!ItemStack.matches(stack, fresh)) {
                player.getInventory().setItem(i, fresh);
                fixed++;
            }
        }
        return fixed;
    }

    /** The plugin kept upgrader charges only in the "Charges: 2/3" lore line. -1 if there is none. */
    private static int loreCharges(ItemStack stack) {
        for (Component line : stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
            var found = java.util.regex.Pattern.compile("Charges: (?:\u00a7.)*(\\d+)").matcher(line.getString());
            if (found.find()) {
                return Integer.parseInt(found.group(1));
            }
        }
        return -1;
    }

    private static Component text(String value) {
        return Component.literal(value).withStyle(style -> style.withItalic(false));
    }
}
