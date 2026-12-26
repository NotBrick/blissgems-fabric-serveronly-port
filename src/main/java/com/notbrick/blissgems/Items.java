package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** Energy bottle, gem upgrader, gem trader and energy withdrawal. */
final class Items {
    private static final String CHARGES = "blissgems:charges";
    private static final Map<UUID, Long> LAST_USE = new HashMap<>();
    private static final Map<UUID, Long> LAST_TRADE = new HashMap<>();

    static void give(ServerPlayer player, ItemStack stack) {
        player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
    }

    /** Null if the item in this hand is not one of ours to handle. */
    static InteractionResult use(ServerPlayer player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        String id = GemItems.idOf(stack);
        switch (id) {
            case "energy_bottle", "gem_upgrader", "gem_trader" -> { }
            // These are beacons underneath: stop them being placed and lost until they are ported.
            // Beacons underneath: never let them be placed.
            case "repair_kit" -> {
                Abilities.tell(player, "\u00a7d\u00a7oTo use the Repair Kit, drop it on top of a Beacon!");
                return InteractionResult.FAIL;
            }
            case "restoration_book" -> {
                Gems.RITES.restoration(player, stack);
                return InteractionResult.FAIL;
            }
            case "revive_beacon" -> {
                Gems.RELICS.activateBeacon(player, stack);
                return InteractionResult.FAIL;
            }
            default -> {
                return null;
            }
        }
        // One click can arrive as both a block use and an item use.
        long now = player.level().getGameTime();
        Long last = LAST_USE.put(player.getUUID(), now);
        if (last != null && now - last <= 8) {
            return InteractionResult.FAIL;
        }
        switch (id) {
            case "energy_bottle" -> bottle(player, stack);
            case "gem_upgrader" -> upgrade(player, stack);
            default -> trade(player, stack);
        }
        return InteractionResult.FAIL;
    }

    private static void bottle(ServerPlayer player, ItemStack stack) {
        if (PlayerData.energy(player) >= Config.getInt("energy.max-energy", 10)) {
            if (!Config.send(player, "energy-already-max")) {
                Abilities.tell(player, "\u00a7c\u00a7oYou already have maximum energy!");
            }
            return;
        }
        stack.shrink(1);
        PlayerData.addEnergy(player, 1);
        if (Config.getBoolean("energy-bottle.play-effects", true)) {
            sound(player, "ENTITY_EXPERIENCE_ORB_PICKUP", 1.0f);
            particles(player, Config.getString("energy-bottle.particle", "HEART"),
                    Config.getInt("energy-bottle.particle-count", 20));
        }
    }

    static void withdraw(ServerPlayer player) {
        if (PlayerData.energy(player) <= 1) {
            Config.send(player, "not-enough-energy");
            return;
        }
        PlayerData.addEnergy(player, -1);
        give(player, GemItems.create("energy_bottle", 0));
        Config.send(player, "energy-withdrawn");
    }

    private static void upgrade(ServerPlayer player, ItemStack upgrader) {
        String gem = GemItems.activeGem(player);
        if (gem.isEmpty()) {
            Config.send(player, "no-gem");
            return;
        }
        if (!gem.endsWith("_t1") || !GemItems.ids().contains(GemItems.type(gem) + "_gem_t2")) {
            Config.send(player, "upgrade-already-tier2");
            return;
        }
        if (!GemItems.replace(player, GemItems.type(gem) + "_gem_t2")) {
            return;
        }
        spendCharge(upgrader);
        if (Config.getBoolean("upgrader.play-effects", true)) {
            sound(player, Config.getString("upgrader.sound", "ENTITY_PLAYER_LEVELUP"), 1.5f);
            particles(player, Config.getString("upgrader.particle", "ENCHANT"),
                    Config.getInt("upgrader.particle-count", 50));
        }
        Config.send(player, "upgrade-success");
        Progress.unlock(player, Achievement.THE_NEXT_LEVEL);
    }

    /** Takes one charge. Returns true if that used up the upgrader. */
    private static boolean spendCharge(ItemStack stack) {
        int max = Config.getInt("upgrader.charges", 3);
        CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        int left = tag.getIntOr(CHARGES, max) - 1;
        if (left <= 0) {
            stack.shrink(1);
            return true;
        }
        tag.putInt(CHARGES, left);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        ItemLore old = stack.get(DataComponents.LORE);
        List<Component> lore = new ArrayList<>(old != null ? old.lines() : List.of());
        lore.removeIf(line -> line.getString().startsWith("\u00a77Charges: "));
        lore.add(Component.literal("\u00a77Charges: \u00a7e" + left + "\u00a77/\u00a7e" + max)
                .withStyle(style -> style.withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return false;
    }

    /** Each carried upgrader loses a charge on death; a broken one takes the gem back to tier 1. */
    static void loseUpgraderCharges(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!GemItems.idOf(stack).equals("gem_upgrader") || !spendCharge(stack)) {
                continue;
            }
            String gem = GemItems.activeGem(player);
            if (gem.endsWith("_t2") && GemItems.replace(player, GemItems.type(gem) + "_gem_t1")) {
                Abilities.tell(player, "\u00a7c\u00a7lYour upgrader broke! Your gem reverted to Tier 1.");
            }
        }
    }

    private static void trade(ServerPlayer player, ItemStack trader) {
        long now = System.currentTimeMillis();
        long wait = LAST_TRADE.getOrDefault(player.getUUID(), 0L)
                + Config.getInt("trader.cooldown", 5) * 1000L - now;
        if (wait > 0) {
            Config.send(player, "trade-cooldown", "seconds", (int) Math.ceil(wait / 1000.0));
            return;
        }
        String gem = GemItems.activeGem(player);
        if (gem.isEmpty()) {
            Config.send(player, "no-gem");
            return;
        }
        List<String> types = Lifecycle.enabledGems();
        types.remove(GemItems.type(gem));
        if (types.isEmpty()) {
            Abilities.tell(player, "\u00a7cNo other gem types available!");
            return;
        }
        String type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        // The new gem keeps the old tier.
        if (!GemItems.replace(player, type + "_gem_t" + (gem.endsWith("_t2") ? 2 : 1))) {
            return;
        }
        trader.shrink(1);
        LAST_TRADE.put(player.getUUID(), now);
        Progress.unlock(player, Achievement.TIME_FOR_A_CHANGE);
        if (Config.getBoolean("trader.play-effects", true)) {
            sound(player, "ENTITY_ENDERMAN_TELEPORT", 1.0f);
            particles(player, "PORTAL", 30);
        }
        Config.send(player, "trade-success", "gem", GemItems.displayName(type));
    }

    /** Takes the plugin's Bukkit-style names, such as ENTITY_PLAYER_LEVELUP. */
    private static void sound(ServerPlayer player, String name, float pitch) {
        for (Identifier id : BuiltInRegistries.SOUND_EVENT.keySet()) {
            if (id.getPath().replace('.', '_').equalsIgnoreCase(name)) {
                SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getValue(id);
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                        sound, SoundSource.PLAYERS, 1.0f, pitch);
                return;
            }
        }
    }

    private static void particles(ServerPlayer player, String name, int count) {
        Identifier id = Identifier.withDefaultNamespace(name.toLowerCase(Locale.ROOT));
        if (BuiltInRegistries.PARTICLE_TYPE.getValue(id) instanceof ParticleOptions particle) {
            ((ServerLevel) player.level()).sendParticles(particle, player.getX(), player.getY() + 1,
                    player.getZ(), count, 0.5, 0.5, 0.5, 0);
        }
    }
}
