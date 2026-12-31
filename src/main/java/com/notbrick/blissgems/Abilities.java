package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Dispatching abilities, and the plugin's cooldown rules. */
final class Abilities {
    enum Slot { PRIMARY, SECONDARY, TERTIARY, QUATERNARY, QUINARY, SENARY }

    /** Abilities that are running now. Their cooldown starts when they end. */
    private static final Map<UUID, Set<String>> ACTIVE = new HashMap<>();
    private static final Map<UUID, Map<String, Scheduler.Task>> ENDING = new HashMap<>();
    private static final Set<UUID> NO_COOLDOWN = new HashSet<>();

    static void use(ServerPlayer player, Slot slot) {
        String id = GemItems.activeGem(player);
        if (id.isEmpty()) {
            tell(player, "\u00a7c\u00a7lYou don't have a gem!");
            return;
        }
        if (PlayerData.energy(player) < 2) {
            Config.send(player, "ability-no-energy");
            return;
        }
        Gem gem = Gems.get(GemItems.type(id));
        if (gem == null) {
            tell(player, "\u00a7eThis gem's abilities are not ported to Fabric yet.");
            return;
        }
        if (GemItems.isGem(GemItems.idOf(player.getMainHandItem()))
                && Gems.WEALTH.isLocked(player, player.getMainHandItem())) {
            return;
        }
        gem.use(player, Gems.tierOf(id), slot);
    }

    static boolean requireTier2(ServerPlayer player, int tier) {
        if (tier < 2) {
            tell(player, "\u00a7c\u00a7oThis ability requires Tier 2!");
            return false;
        }
        return true;
    }

    /** All the checks before an ability runs. Being on cooldown is silent, as in the plugin. */
    static boolean canUse(ServerPlayer player, String key) {
        if (PlayerData.energy(player) < 2) {
            Config.send(player, "ability-no-energy");
            return false;
        }
        if (!key.startsWith("astra-") && Gems.ASTRA.suppresses(player)) {
            tell(player, "\u00a74\u00a7l\u00a7oYour gem abilities are nullified by a Dimensional Void!");
            return false;
        }
        if (isActive(player, key)) {
            tell(player, "\u00a7c\u00a7oThis ability is currently active!");
            return false;
        }
        return ready(player, key);
    }

    static boolean ready(ServerPlayer player, String key) {
        return remaining(player, key) == 0 && !isActive(player, key);
    }

    static int remaining(ServerPlayer player, String key) {
        return NO_COOLDOWN.contains(player.getUUID()) ? 0 : PlayerData.remainingSeconds(player, key);
    }

    static boolean isActive(ServerPlayer player, String key) {
        return ACTIVE.getOrDefault(player.getUUID(), Set.of()).contains(key);
    }

    /** Starts the cooldown. */
    static void used(ServerPlayer player, String key) {
        if (!NO_COOLDOWN.contains(player.getUUID())) {
            PlayerData.startCooldown(player, key);
        }
    }

    static void usedFor(ServerPlayer player, String key, int seconds) {
        UUID id = player.getUUID();
        if (NO_COOLDOWN.contains(id)) {
            return;
        }
        Scheduler.Task old = ENDING.computeIfAbsent(id, unused -> new HashMap<>()).remove(key);
        if (old != null) {
            old.cancel();
        }
        if (seconds <= 0) {
            used(player, key);
            return;
        }
        ACTIVE.computeIfAbsent(id, unused -> new HashSet<>()).add(key);
        ENDING.get(id).put(key, Scheduler.later(seconds * 20, () -> end(player, key)));
    }

    static void end(ServerPlayer player, String key) {
        UUID id = player.getUUID();
        Map<String, Scheduler.Task> tasks = ENDING.get(id);
        if (tasks != null) {
            Scheduler.Task task = tasks.remove(key);
            if (task != null) {
                task.cancel();
            }
        }
        Set<String> active = ACTIVE.get(id);
        if (active != null && active.remove(key)) {
            used(player, key);
        }
    }

    /** Operators' testing switch. Returns true if cooldowns are now off. */
    static boolean toggleNoCooldown(ServerPlayer player) {
        if (NO_COOLDOWN.remove(player.getUUID())) {
            return false;
        }
        clearCooldowns(player);
        NO_COOLDOWN.add(player.getUUID());
        return true;
    }

    static void clearCooldowns(ServerPlayer player) {
        UUID id = player.getUUID();
        Map<String, Scheduler.Task> tasks = ENDING.remove(id);
        if (tasks != null) {
            tasks.values().forEach(Scheduler.Task::cancel);
        }
        ACTIVE.remove(id);
        PlayerData.clearCooldowns(player);
    }

    /** Running abilities end with their cooldown when the player leaves. */
    static void leave(ServerPlayer player) {
        for (String key : new HashSet<>(ACTIVE.getOrDefault(player.getUUID(), Set.of()))) {
            end(player, key);
        }
    }

    static void clear() {
        ACTIVE.clear();
        ENDING.clear();
        NO_COOLDOWN.clear();
    }

    static void announce(ServerPlayer player, String ability) {
        Config.send(player, "ability-activated", "ability", ability);
    }

    static void tell(ServerPlayer player, String message) {
        Fx.tell(player, message);
    }
}
