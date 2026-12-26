package com.notbrick.blissgems;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** The gem registry and the plugin's rules for who counts as owning which gem. */
final class Gems {
    static final AstraGem ASTRA = new AstraGem();
    static final FireGem FIRE = new FireGem();
    static final PuffGem PUFF = new PuffGem();
    static final StrengthGem STRENGTH = new StrengthGem();
    static final LifeGem LIFE = new LifeGem();
    static final FluxGem FLUX = new FluxGem();
    static final SpeedGem SPEED = new SpeedGem();
    static final WealthGem WEALTH = new WealthGem();
    /** Not a gem: registered here to receive the same hooks. */
    static final Relics RELICS = new Relics();
    static final Rites RITES = new Rites();

    private static final Map<String, Gem> ALL = new LinkedHashMap<>();

    static {
        for (Gem gem : new Gem[] {ASTRA, FIRE, PUFF, STRENGTH, LIFE, FLUX, SPEED, WEALTH, RELICS, RITES}) {
            ALL.put(gem.type, gem);
        }
    }

    static Gem get(String type) {
        return ALL.get(type);
    }

    static Iterable<Gem> all() {
        return ALL.values();
    }

    private static boolean is(ItemStack stack, String type) {
        String id = GemItems.idOf(stack);
        return GemItems.isGem(id) && GemItems.type(id).equals(type);
    }

    private static boolean held(ServerPlayer player, String type) {
        return is(player.getOffhandItem(), type) || is(player.getMainHandItem(), type);
    }

    private static boolean hotbarPassives() {
        return Config.getBoolean("passives.apply-in-hotbar", true);
    }

    static boolean has(ServerPlayer player, String type) {
        if (held(player, type)) {
            return true;
        }
        if (hotbarPassives()) {
            for (int slot = 0; slot < 9; slot++) {
                if (is(player.getInventory().getItem(slot), type)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Offhand, then main hand, then the hotbar if passives apply there. Empty if none. */
    static String passiveGem(ServerPlayer player) {
        String id = GemItems.idOf(player.getOffhandItem());
        if (GemItems.isGem(id)) {
            return id;
        }
        id = GemItems.idOf(player.getMainHandItem());
        if (GemItems.isGem(id)) {
            return id;
        }
        if (hotbarPassives()) {
            for (int slot = 0; slot < 9; slot++) {
                id = GemItems.idOf(player.getInventory().getItem(slot));
                if (GemItems.isGem(id)) {
                    return id;
                }
            }
        }
        return "";
    }

    static int tierOf(String id) {
        return id.endsWith("_t2") ? 2 : 1;
    }

    static int tierFor(ServerPlayer player, String type) {
        if (!held(player, type) && hotbarPassives()) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (is(stack, type)) {
                    return tierOf(GemItems.idOf(stack));
                }
            }
        }
        return tierOf(passiveGem(player));
    }

    static int passiveInterval() {
        return Math.max(1, Config.getInt("passives.update-interval", 20));
    }

    static boolean passivesActive(ServerPlayer player) {
        return PlayerData.energy(player) >= 1;
    }
}
