package com.notbrick.blissgems;

import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.InteractionHand;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Port of WealthAbilities and the Wealth passives. */
final class WealthGem extends Gem {
    private static final int GREEN = 0x00FF5A;
    /** Custom data keys holding the level an enchantment had before Amplification. */
    private static final String AMP = "blissgems:amp_";
    private static final EquipmentSlot[] ARMOR =
            {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Set<String> MOB_DROPS = Set.of("rotten_flesh", "bone", "spider_eye", "string",
            "gunpowder", "ender_pearl", "blaze_rod", "ghast_tear", "magma_cream", "slime_ball",
            "prismarine_shard", "prismarine_crystals", "rabbit_hide", "rabbit_foot", "phantom_membrane");
    private static final Map<String, String> SMELTED = Map.ofEntries(
            Map.entry("iron_ore", "iron_ingot"), Map.entry("deepslate_iron_ore", "iron_ingot"),
            Map.entry("gold_ore", "gold_ingot"), Map.entry("deepslate_gold_ore", "gold_ingot"),
            Map.entry("nether_gold_ore", "gold_ingot"), Map.entry("copper_ore", "copper_ingot"),
            Map.entry("deepslate_copper_ore", "copper_ingot"), Map.entry("ancient_debris", "netherite_scrap"),
            Map.entry("sand", "glass"), Map.entry("cobblestone", "stone"), Map.entry("raw_iron_block", "iron_block"),
            Map.entry("raw_gold_block", "gold_block"), Map.entry("raw_copper_block", "copper_block"));

    private final Set<UUID> unfortunate = new HashSet<>();
    private final Map<UUID, ItemStack> locked = new HashMap<>();
    private final Set<UUID> richRush = new HashSet<>();
    private final Set<UUID> amplified = new HashSet<>();

    WealthGem() {
        super("wealth");
    }

    // ---- abilities ----

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        // Every Wealth ability needs Tier 2 in the plugin, including the primary.
        if (!Abilities.requireTier2(player, tier)) {
            return;
        }
        switch (slot) {
            case PRIMARY -> unfortunate(player);
            case SECONDARY -> richRush(player);
            case TERTIARY -> itemLock(player);
            case QUATERNARY -> amplification(player);
            default -> { }
        }
    }

    private static int duration(String key) {
        return Config.getInt("abilities.durations." + key, 10);
    }

    private static ServerPlayer target(ServerPlayer player, String key, String refusal) {
        LivingEntity found = Fx.lookingAt(player, Config.getDouble("abilities." + key + ".range", 15), 0.3,
                entity -> entity instanceof ServerPlayer);
        if (!(found instanceof ServerPlayer target)) {
            Abilities.tell(player, "\u00a7cNo player target found!");
            return null;
        }
        if (Fx.trusted(player, target)) {
            Abilities.tell(player, refusal);
            return null;
        }
        return target;
    }

    private static void sparkle(LivingEntity entity, int count) {
        Fx.particles(Fx.level(entity), Fx.dust(GREEN, 1.5), entity.position().add(0, 1, 0), count, 0.5, 0.8, 0.5, 0);
    }

    private void unfortunate(ServerPlayer player) {
        if (!Abilities.canUse(player, "wealth-unfortunate")) {
            return;
        }
        ServerPlayer target = target(player, "wealth-unfortunate",
                "\u00a7c\u00a7lYou cannot use Unfortunate on a trusted player!");
        if (target == null) {
            return;
        }
        int seconds = duration("wealth-unfortunate");
        UUID id = target.getUUID();
        unfortunate.add(id);
        Scheduler.later(seconds * 20, () -> {
            if (unfortunate.remove(id)) {
                Abilities.tell(target, "\u00a7a\u00a7oUnfortunate has worn off.");
            }
            Abilities.end(player, "wealth-unfortunate");
        });
        sparkle(target, 30);
        Fx.particles(Fx.level(target), "smoke", target.position().add(0, 1, 0), 20, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "entity.witch.celebrate", 1.0, 0.8);
        Abilities.tell(target, "\u00a7c\u00a7oYou've been afflicted with Unfortunate! Actions disabled for "
                + seconds + "s!");
        Abilities.usedFor(player, "wealth-unfortunate", seconds);
        Abilities.announce(player, "Unfortunate");
    }

    private void itemLock(ServerPlayer player) {
        if (!Abilities.canUse(player, "wealth-item-lock")) {
            return;
        }
        ServerPlayer target = target(player, "wealth-item-lock",
                "\u00a7c\u00a7lYou cannot use Item Lock on a trusted player!");
        if (target == null) {
            return;
        }
        ItemStack held = target.getMainHandItem();
        if (held.isEmpty()) {
            Abilities.tell(player, "\u00a7cTarget isn't holding an item!");
            return;
        }
        int seconds = duration("wealth-item-lock");
        UUID id = target.getUUID();
        locked.put(id, held.copy());
        // Cuts off a bow already drawn or food already being eaten.
        target.stopUsingItem();
        Scheduler.later(seconds * 20, () -> {
            if (locked.remove(id) != null) {
                Abilities.tell(target, "\u00a7a\u00a7oItem Lock has worn off.");
            }
            Abilities.end(player, "wealth-item-lock");
        });
        sparkle(target, 30);
        Fx.sound(target, "block.chain.place", 1.0, 0.5);
        Abilities.tell(target, "\u00a7c\u00a7oYour " + held.getHoverName().getString() + " has been locked for "
                + seconds + "s!");
        Abilities.usedFor(player, "wealth-item-lock", seconds);
        Abilities.announce(player, "Item Lock");
    }

    private void richRush(ServerPlayer player) {
        if (!Abilities.canUse(player, "wealth-rich-rush")) {
            return;
        }
        int seconds = duration("wealth-rich-rush");
        UUID id = player.getUUID();
        Fx.effectLevel(player, MobEffects.HASTE, seconds * 20, "abilities.wealth-rich-rush.haste-level", 3,
                false, true);
        Fx.effectLevel(player, MobEffects.LUCK, seconds * 20, "abilities.wealth-rich-rush.luck-level", 4,
                false, true);
        richRush.add(id);
        Scheduler.later(seconds * 20, () -> {
            if (richRush.remove(id)) {
                Abilities.tell(player, "\u00a7e\u00a7oRich Rush has worn off.");
            }
            Abilities.end(player, "wealth-rich-rush");
        });
        Fx.soundTo(player, "entity.player.levelup", 1.0, 1.5);
        sparkle(player, 50);
        Fx.particles(player, "totem_of_undying", 1.0, 40, 0.5, 0.1);
        Abilities.usedFor(player, "wealth-rich-rush", seconds);
        Abilities.announce(player, "Rich Rush");
        Abilities.tell(player, "\u00a76\u00a7lRich Rush! \u00a7eMob and ore drops doubled for " + seconds + "s!");
    }

    private void amplification(ServerPlayer player) {
        if (!Abilities.canUse(player, "wealth-amplification")) {
            return;
        }
        UUID id = player.getUUID();
        if (amplified.contains(id)) {
            Abilities.tell(player, "\u00a7c\u00a7oAmplification is already active!");
            return;
        }
        int seconds = duration("wealth-amplification");
        boolean any = false;
        for (EquipmentSlot slot : ARMOR) {
            any |= amplify(player.getItemBySlot(slot));
        }
        any |= amplify(player.getMainHandItem());
        any |= amplify(player.getOffhandItem());
        amplified.add(id);
        Scheduler.later(seconds * 20, () -> {
            if (amplified.remove(id) && !player.hasDisconnected()) {
                revertAll(player);
                Abilities.tell(player, "\u00a7e\u00a7oAmplification has worn off. Enchantments restored.");
            }
            Abilities.end(player, "wealth-amplification");
        });
        Fx.soundTo(player, "block.beacon.power_select", 1.0, 1.5);
        sparkle(player, 100);
        Fx.particles(player, "enchant", 1.0, 80, 0.5, 0.5);
        if (any) {
            Progress.unlock(player, Achievement.BOUNDARY_BREAK);
        }
        Abilities.usedFor(player, "wealth-amplification", seconds);
        Abilities.announce(player, "Amplification");
    }

    private static CompoundTag data(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    private static boolean amplify(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        CompoundTag tag = data(stack);
        boolean changed = false;
        for (var holder : List.copyOf(EnchantmentHelper.getEnchantmentsForCrafting(stack).keySet())) {
            String name = holder.getRegisteredName();
            String path = name.substring(name.indexOf(':') + 1);
            // Gem auto-enchants and already amplified levels are left alone.
            if (tag.contains("blissgems:ae_" + path) || tag.contains(AMP + name)) {
                continue;
            }
            int level = EnchantmentHelper.getItemEnchantmentLevel(holder, stack);
            tag.putInt(AMP + name, level);
            EnchantmentHelper.updateEnchantments(stack, enchantments -> enchantments.set(holder,
                    level + Config.getInt("abilities.wealth-amplification.bonus-levels", 1)));
            changed = true;
        }
        if (changed) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return changed;
    }

    private static void revert(ItemStack stack) {
        if (stack.isEmpty() || stack.get(DataComponents.CUSTOM_DATA) == null) {
            return;
        }
        CompoundTag tag = data(stack);
        boolean changed = false;
        for (String key : new ArrayList<>(tag.keySet())) {
            if (!key.startsWith(AMP)) {
                continue;
            }
            int level = tag.getIntOr(key, 0);
            for (var holder : List.copyOf(EnchantmentHelper.getEnchantmentsForCrafting(stack).keySet())) {
                if (holder.getRegisteredName().equals(key.substring(AMP.length()))) {
                    EnchantmentHelper.updateEnchantments(stack, enchantments -> enchantments.set(holder, level));
                }
            }
            tag.remove(key);
            changed = true;
        }
        if (changed) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    private static void revertAll(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            revert(player.getInventory().getItem(i));
        }
        for (EquipmentSlot slot : ARMOR) {
            revert(player.getItemBySlot(slot));
        }
    }

    /** Cheaper trades for a Wealth owner, set just before the trading screen opens. */
    void registerDiscount() {
        UseEntityCallback.EVENT.register((user, level, hand, entity, hit) -> {
            if (user instanceof ServerPlayer player && hand == InteractionHand.MAIN_HAND
                    && entity instanceof Merchant merchant && merchant.getTradingPlayer() == null
                    && active(player)) {
                int tier = tier(player);
                double off = Config.getDouble("passives.wealth.tier" + tier + ".villager-discount",
                        tier == 1 ? 0.1 : 0.2);
                // Vanilla adds its own reputation discounts on top when the screen opens.
                for (MerchantOffer offer : merchant.getOffers()) {
                    offer.resetSpecialPriceDiff();
                    offer.addToSpecialPriceDiff(-(int) Math.floor(offer.getBaseCostA().getCount() * off));
                }
            }
            return InteractionResult.PASS;
        });
    }

    // ---- passives ----

    @Override
    void passive(ServerPlayer player, int tier) {
        int ticks = Gems.passiveInterval() + 10;
        Fx.effect(player, MobEffects.LUCK, ticks,
                Config.getInt("passives.wealth.tier" + tier + ".luck-level", tier == 1 ? 0 : 1), true, false);
        Fx.effect(player, MobEffects.HERO_OF_THE_VILLAGE, ticks, 0, true, false);
    }

    /** Catches amplified items that left the inventory and came back after the effect ended. */
    @Override
    void tick(ServerPlayer player) {
        if (player.tickCount % 20 == 0 && !amplified.contains(player.getUUID())) {
            revertAll(player);
        }
    }

    /** Extra wear on a victim's armor, and mending for your own. */
    @Override
    void onHit(ServerPlayer attacker, LivingEntity victim) {
        if (!active(attacker)) {
            return;
        }
        String base = "passives.wealth.tier" + tier(attacker);
        boolean mended = false;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack own = attacker.getItemBySlot(slot);
            if (own.isDamageableItem() && own.getDamageValue() > 0) {
                own.setDamageValue(Math.max(0, own.getDamageValue()
                        - Config.getInt(base + ".armor-mend-amount", 2)));
                mended = true;
            }
        }
        if (mended) {
            Fx.particles(Fx.level(attacker), Fx.dust(GREEN, 0.8), attacker.position().add(0, 1, 0), 8,
                    0.3, 0.3, 0.3, 0);
        }
        if (victim instanceof ServerPlayer other && !Fx.trusted(attacker, other)) {
            for (EquipmentSlot slot : ARMOR) {
                ItemStack theirs = other.getItemBySlot(slot);
                if (theirs.isDamageableItem()) {
                    theirs.setDamageValue(Math.min(theirs.getMaxDamage() - 1, theirs.getDamageValue()
                            + Config.getInt(base + ".durability-chip-extra-damage", 1)));
                }
            }
        }
    }

    /** Rich Rush: a second copy of natural mob drops. */
    @Override
    void onKill(ServerPlayer killer, LivingEntity dead) {
        if (!richRush.contains(killer.getUUID()) || dead instanceof ServerPlayer) {
            return;
        }
        ServerLevel level = Fx.level(dead);
        AABB box = dead.getBoundingBox().inflate(1.5);
        Scheduler.later(1, () -> {
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, box, item -> item.tickCount <= 2)) {
                ItemStack stack = drop.getItem();
                if (MOB_DROPS.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath())
                        && GemItems.idOf(stack).isEmpty() && stack.get(DataComponents.CUSTOM_NAME) == null) {
                    Block.popResource(level, drop.blockPosition(), stack.copy());
                }
            }
        });
    }

    // ---- hooks ----

    void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(source.getEntity() instanceof ServerPlayer attacker && fails(attacker, "attack")));

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return true;
            }
            if (isLocked(serverPlayer, serverPlayer.getMainHandItem())) {
                refuse(serverPlayer);
                return false;
            }
            return !fails(serverPlayer, "block-break");
        });

        // Melee with a locked weapon.
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer serverPlayer
                        && isLocked(serverPlayer, serverPlayer.getMainHandItem())
                        ? refuse(serverPlayer) : InteractionResult.PASS);

        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
                drops(serverPlayer, serverLevel, pos, state);
            }
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (player instanceof ServerPlayer serverPlayer) {
                ItemStack stack = serverPlayer.getItemInHand(hand);
                String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                if (isLocked(serverPlayer, stack)
                        || stack.has(DataComponents.FOOD) && fails(serverPlayer, "eat")
                        || (name.equals("bow") || name.equals("crossbow")) && fails(serverPlayer, "bow")) {
                    return refuse(serverPlayer);
                }
            }
            return InteractionResult.PASS;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer serverPlayer) {
                ItemStack stack = serverPlayer.getItemInHand(hand);
                if (isLocked(serverPlayer, stack)
                        || stack.getItem() instanceof BlockItem && fails(serverPlayer, "block-place")) {
                    return refuse(serverPlayer);
                }
            }
            return InteractionResult.PASS;
        });

        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer serverPlayer
                        && isLocked(serverPlayer, serverPlayer.getItemInHand(hand))
                        ? refuse(serverPlayer) : InteractionResult.PASS);

        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                player instanceof ServerPlayer serverPlayer
                        && isLocked(serverPlayer, serverPlayer.getItemInHand(hand))
                        ? refuse(serverPlayer) : InteractionResult.PASS);
    }

    private static InteractionResult refuse(ServerPlayer player) {
        // The client has already predicted the action, so send the real inventory back.
        player.containerMenu.sendAllDataToRemote();
        return InteractionResult.FAIL;
    }

    boolean isLocked(ServerPlayer player, ItemStack stack) {
        ItemStack item = locked.get(player.getUUID());
        // Type and name only: durability and gem auto-enchants change the rest while the lock runs.
        if (item == null || !stack.is(item.getItem()) || !stack.getHoverName().equals(item.getHoverName())) {
            return false;
        }
        Abilities.tell(player, "\u00a7c\u00a7oThis item is locked!");
        return true;
    }

    private boolean fails(ServerPlayer player, String action) {
        if (!unfortunate.contains(player.getUUID()) || ThreadLocalRandom.current().nextDouble()
                >= Config.getDouble("passives.unfortunate." + action + "-fail-chance", 0.5)) {
            return false;
        }
        Fx.soundTo(player, "block.anvil.land", 0.4, 1.0);
        Abilities.tell(player, "\u00a7c\u00a7oYou can't do that while Unfortunate!");
        return true;
    }

    /** Auto-smelt (Fire, or Wealth Tier 2), double debris, and Rich Rush ores. */
    private void drops(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        ItemStack tool = player.getMainHandItem();
        boolean silk = EnchantmentHelper.getEnchantmentsForCrafting(tool).keySet().stream()
                .anyMatch(holder -> holder.getRegisteredName().equals("minecraft:silk_touch"));
        boolean wealth = active(player);
        boolean fire = Gems.FIRE.active(player);
        List<ItemEntity> fresh = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.5),
                item -> item.tickCount == 0);
        // Nothing dropped means the wrong tool or creative mode.
        if (fresh.isEmpty()) {
            return;
        }
        boolean smelt = !silk && !"off".equals(PlayerData.extra(player, "autosmelt")) && SMELTED.containsKey(block) && (fire || wealth && tier(player) >= 2);
        if (smelt) {
            fresh.forEach(ItemEntity::discard);
            Block.popResource(level, pos, stack(SMELTED.get(block)));
        }
        if (wealth && block.equals("ancient_debris")
                && Config.getBoolean("passives.wealth.tier" + tier(player) + ".double-debris", true)) {
            Block.popResource(level, pos, stack(smelt ? "netherite_scrap" : "ancient_debris"));
            Fx.soundTo(player, "entity.experience_orb.pickup", 1.0, 1.2);
            Abilities.tell(player, "\u00a7a\u00a7oDouble Debris!");
        }
        if (!silk && richRush.contains(player.getUUID()) && (block.endsWith("_ore") || block.equals("ancient_debris"))) {
            for (ItemStack drop : Block.getDrops(state, level, pos, null, player, tool)) {
                Block.popResource(level, pos, drop);
            }
        }
    }

    private static ItemStack stack(String name) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(name));
        return new ItemStack(item);
    }

    boolean totemFails(ServerPlayer player) {
        return fails(player, "totem");
    }

    /** A second netherite scrap for each one taken from a furnace. */
    void doubleScrap(ServerPlayer player, ItemStack taken, int count) {
        if (count > 0 && active(player) && BuiltInRegistries.ITEM.getKey(taken.getItem()).getPath()
                .equals("netherite_scrap")
                && Config.getBoolean("passives.wealth.tier" + tier(player) + ".double-debris", true)) {
            Items.give(player, new ItemStack(taken.getItem(), count));
            Abilities.tell(player, "\u00a7a\u00a7oDouble Debris! Extra netherite scrap!");
        }
    }

    // ---- pockets ----

    /** Nine saved slots, opened with /bliss pockets. */
    void pockets(ServerPlayer player) {
        if (!has(player) || !Abilities.requireTier2(player, tier(player))) {
            return;
        }
        var ops = Fx.level(player).registryAccess().createSerializationContext(JsonOps.INSTANCE);
        SimpleContainer contents = new SimpleContainer(9) {
            private boolean loading = true;

            {
                String saved = PlayerData.extra(player, "pockets");
                if (saved != null) {
                    int slot = 0;
                    for (JsonElement element : JsonParser.parseString(saved).getAsJsonArray()) {
                        int index = slot++;
                        if (!element.isJsonNull()) {
                            ItemStack.CODEC.parse(ops, element).result().ifPresent(item -> setItem(index, item));
                        }
                    }
                }
                loading = false;
            }

            @Override
            public void setChanged() {
                super.setChanged();
                if (loading) {
                    return;
                }
                JsonArray array = new JsonArray();
                for (int i = 0; i < getContainerSize(); i++) {
                    ItemStack item = getItem(i);
                    array.add(item.isEmpty() ? com.google.gson.JsonNull.INSTANCE
                            : ItemStack.CODEC.encodeStart(ops, item).getOrThrow());
                }
                PlayerData.setExtra(player, "pockets", array.toString());
            }
        };
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, viewer) -> new ChestMenu(MenuType.GENERIC_9x1, id, inventory, contents, 1),
                Component.literal("\u00a76\u00a7lPockets")));
        Fx.soundTo(player, "block.chest.open", 1.0, 1.0);
    }

    @Override
    void leave(ServerPlayer player) {
        UUID id = player.getUUID();
        if (amplified.remove(id)) {
            revertAll(player);
            Abilities.end(player, "wealth-amplification");
        }
        unfortunate.remove(id);
        locked.remove(id);
        if (richRush.remove(id)) {
            Abilities.end(player, "wealth-rich-rush");
        }
    }

    @Override
    void stop(net.minecraft.server.MinecraftServer server) {
        server.getPlayerList().getPlayers().forEach(WealthGem::revertAll);
        unfortunate.clear();
        locked.clear();
        richRush.clear();
        amplified.clear();
    }
}
