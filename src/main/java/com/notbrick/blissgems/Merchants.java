package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.phys.Vec3;

/** Port of MaceVillagerManager and its listener, plus the Wealth villager discount. */
final class Merchants {
    private static final String TYPE = "blissgems.merchant.";
    private static final String TRADED = "blissgems.traded.";
    private static final String SOUL = "blissgems:soul";
    private static final String HISTORY = "blissgems:soul_history";

    private record Kind(String name, String profession, String biome, String mace, int maceDiamonds,
                        List<String> armor, List<Integer> scrap) {
    }

    private static Kind kind(String type) {
        return switch (type) {
            case "mace1" -> new Kind("\u00a7e\u00a7lMace Artisan \u00a77(Triad I)", "weaponsmith", "plains",
                    "mace_1", 32, List.of("netherite_helmet_mythic"), List.of(32));
            case "mace2" -> new Kind("\u00a7c\u00a7lMace Warden \u00a77(Triad II)", "armorer", "taiga",
                    "mace_limited", 32, List.of("netherite_chestplate_mythic", "netherite_leggings_mythic"),
                    List.of(48, 40));
            case "mace3" -> new Kind("\u00a7b\u00a7lMace Champion \u00a77(Triad III)", "toolsmith", "desert",
                    "mace_3", 32, List.of("netherite_boots_mythic"), List.of(32));
            default -> null;
        };
    }

    static void register() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer serverPlayer && hand == InteractionHand.MAIN_HAND
                    && entity instanceof Merchant merchant) {
                return interact(serverPlayer, entity, merchant);
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer serverPlayer && serverPlayer.isShiftKeyDown()) {
                ItemStack stack = serverPlayer.getItemInHand(hand);
                String type = read(stack, SOUL);
                if (!type.isEmpty()) {
                    Entity villager = spawn(Fx.level(serverPlayer),
                            Vec3.atBottomCenterOf(hit.getBlockPos().above()), type);
                    if (villager != null) {
                        for (String tag : read(stack, HISTORY).split(";")) {
                            if (!tag.isEmpty()) {
                                villager.addTag(tag);
                            }
                        }
                        stack.shrink(1);
                        Fx.sound(villager, "entity.evoker.prepare_summon", 1, 1.4);
                        Fx.tell(serverPlayer, "\u00a7a\u00a7l\u2726 [SOUL FORM] \u00a77Villager released! "
                                + "All trade history preserved.");
                    }
                    return InteractionResult.FAIL;
                }
            }
            return InteractionResult.PASS;
        });
    }

    private static String typeOf(Entity entity) {
        return entity.entityTags().stream().filter(tag -> tag.startsWith(TYPE))
                .map(tag -> tag.substring(TYPE.length())).findFirst().orElse("");
    }

    /** Spawns a custom merchant, or returns null for an unknown type. */
    static Entity spawn(ServerLevel level, Vec3 at, String type) {
        Kind kind = kind(type);
        if (kind == null) {
            return null;
        }
        String unique = "blissgems.new." + UUID.randomUUID();
        // Level 5 so vanilla never adds trades of its own.
        String command = String.format(java.util.Locale.ROOT,
                "summon minecraft:villager %.2f %.2f %.2f {Tags:[\"%s\",\"%s\"],PersistenceRequired:1b,"
                        + "CustomNameVisible:1b,CustomName:\"%s\",VillagerData:{profession:\"minecraft:%s\","
                        + "type:\"minecraft:%s\",level:5}}",
                at.x, at.y, at.z, TYPE + type, unique, kind.name(), kind.profession(), kind.biome());
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), command);
        for (LivingEntity entity : Fx.living(level, at, 2)) {
            if (entity.entityTags().contains(unique) && entity instanceof Merchant merchant) {
                entity.removeTag(unique);
                stock(merchant, kind);
                return entity;
            }
        }
        return null;
    }

    private static void stock(Merchant merchant, Kind kind) {
        MerchantOffers offers = merchant.getOffers();
        offers.clear();
        offers.add(offer(Items.DIAMOND, kind.maceDiamonds(), GemItems.create(kind.mace(), 0)));
        for (int i = 0; i < kind.armor().size(); i++) {
            offers.add(offer(Items.NETHERITE_SCRAP, kind.scrap().get(i), GemItems.create(kind.armor().get(i), 0)));
        }
    }

    private static MerchantOffer offer(net.minecraft.world.item.Item second, int count, ItemStack result) {
        return new MerchantOffer(new ItemCost(Items.EMERALD, 64), Optional.of(new ItemCost(second, count)),
                result, 1, 0, 0);
    }

    private static InteractionResult interact(ServerPlayer player, Entity entity, Merchant merchant) {
        String type = typeOf(entity);
        if (type.isEmpty()) {
            discount(player, merchant);
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            ItemStack soul = soul(entity, type);
            entity.discard();
            com.notbrick.blissgems.Items.give(player, soul);
            Fx.soundTo(player, "entity.illusioner.mirror_move", 1, 1.2);
            Fx.tell(player, "\u00a7d\u00a7l\u2726 [SOUL FORM] \u00a77Villager bound! Shift right-click a block "
                    + "to restore it.");
            return InteractionResult.FAIL;
        }
        if (merchant.getTradingPlayer() != null) {
            return InteractionResult.PASS;
        }
        // One purchase per item per player: offers this player has used show as sold out to them.
        MerchantOffers offers = merchant.getOffers();
        String suffix = "." + player.getStringUUID();
        for (int i = 0; i < offers.size(); i++) {
            if (entity.entityTags().contains(TRADED + i + suffix)) {
                offers.get(i).setToOutOfStock();
            } else {
                offers.get(i).resetUses();
            }
        }
        boolean[] opened = {false};
        Scheduler.every(1, () -> {
            boolean trading = merchant.getTradingPlayer() == player;
            opened[0] |= trading;
            if (opened[0]) {
                for (int i = 0; i < offers.size(); i++) {
                    if (offers.get(i).getUses() > 0) {
                        entity.addTag(TRADED + i + suffix);
                    }
                }
            }
            return trading;
        });
        return InteractionResult.PASS;
    }

    private static void discount(ServerPlayer player, Merchant merchant) {
        if (merchant.getTradingPlayer() != null || !Gems.WEALTH.active(player)) {
            return;
        }
        int tier = Gems.WEALTH.tier(player);
        double off = Config.getDouble("passives.wealth.tier" + tier + ".villager-discount", tier == 1 ? 0.1 : 0.2);
        // Vanilla adds its own reputation discounts on top when the screen opens.
        for (MerchantOffer offer : merchant.getOffers()) {
            offer.resetSpecialPriceDiff();
            offer.addToSpecialPriceDiff(-(int) Math.floor(offer.getBaseCostA().getCount() * off));
        }
    }

    private static ItemStack soul(Entity villager, String type) {
        ItemStack soul = new ItemStack(Items.NETHER_STAR);
        CompoundTag tag = new CompoundTag();
        tag.putString(SOUL, type);
        tag.putString(HISTORY, String.join(";",
                new ArrayList<>(villager.entityTags()).stream().filter(t -> t.startsWith(TRADED)).toList()));
        soul.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        soul.set(DataComponents.CUSTOM_NAME, Text.legacy("\u00a7d\u00a7lVillager Soul \u00a78("
                + kind(type).name() + "\u00a78)", null));
        soul.set(DataComponents.LORE, new ItemLore(List.of(
                Text.legacy("\u00a77Captured soul of a specialized merchant.", null),
                Text.legacy("\u00a7eShift + Right-Click block to release.", null))));
        return soul;
    }

    private static String read(ItemStack stack, String key) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(key, "");
    }
}
