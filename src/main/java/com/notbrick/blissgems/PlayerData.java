package com.notbrick.blissgems;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/** Energy, cooldowns and trust, saved in the world folder. */
final class PlayerData {
    static final class Entry {
        Integer energy;
        Map<String, Long> cooldowns = new HashMap<>();
        Set<UUID> trusted = new HashSet<>();
        Boolean clickActivation;
        Map<String, String> bindings;
        boolean receivedFirstGem;
        List<String> stashedGems;
        String name;
        int kills;
        int deaths;
        long playMs;
        Set<String> achievements = new HashSet<>();
        /** Small per-feature values that must survive a restart. */
        Map<String, String> extra = new HashMap<>();
    }

    private static final class Store {
        Map<UUID, Entry> players = new HashMap<>();
        boolean smpStarted;
        /** Set by /bliss smp stop, so it also overrides smp.started in the config. */
        boolean smpStopped;
        /** Goes up on every stop. Gems made in an earlier season are removed wherever they turn up. */
        int season;
    }

    private static Store store = new Store();
    private static Path file;
    private static boolean dirty;

    static void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("blissgems.json");
        store = new Store();
        if (!Files.exists(file)) {
            return;
        }
        try (Reader in = Files.newBufferedReader(file)) {
            Store loaded = new Gson().fromJson(in, Store.class);
            if (loaded != null) {
                store = loaded;
            }
        } catch (IOException e) {
            // Refuse to start rather than overwrite everyone's energy with defaults.
            throw new IllegalStateException("Could not read " + file, e);
        }
    }

    static void saveIfDirty() {
        if (dirty) {
            save();
        }
    }

    static void save() {
        if (file == null) {
            return;
        }
        // Write a temporary file first so a crash mid-write cannot corrupt the data.
        Path temp = file.resolveSibling("blissgems.json.tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp)) {
                new Gson().toJson(store, out);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            BlissGems.LOG.warn("Could not save {}", file, e);
        }
    }

    private static Entry entry(ServerPlayer player) {
        return store.players.computeIfAbsent(player.getUUID(), id -> new Entry());
    }

    static void rememberName(ServerPlayer player) {
        entry(player).name = player.getScoreboardName();
        dirty = true;
    }

    static String name(UUID id) {
        Entry found = store.players.get(id);
        return found == null || found.name == null ? "Unknown" : found.name;
    }

    static void addKill(ServerPlayer player) {
        entry(player).kills++;
        dirty = true;
    }

    static void addDeath(ServerPlayer player) {
        entry(player).deaths++;
        dirty = true;
    }

    static int killCount(ServerPlayer player) {
        return entry(player).kills;
    }

    static int deathCount(ServerPlayer player) {
        return entry(player).deaths;
    }

    static Map<UUID, Integer> kills() {
        Map<UUID, Integer> result = new HashMap<>();
        store.players.forEach((id, found) -> {
            if (found.kills > 0) {
                result.put(id, found.kills);
            }
        });
        return result;
    }

    static void addPlayTime(ServerPlayer player, long milliseconds) {
        entry(player).playMs += milliseconds;
        dirty = true;
    }

    static long playTime(ServerPlayer player) {
        return entry(player).playMs;
    }

    static Set<String> unlocked(ServerPlayer player) {
        return Set.copyOf(entry(player).achievements);
    }

    /** True if this is new. */
    static boolean unlock(ServerPlayer player, String achievement) {
        boolean added = entry(player).achievements.add(achievement);
        dirty |= added;
        return added;
    }

    static Set<UUID> trusted(ServerPlayer owner) {
        return Set.copyOf(entry(owner).trusted);
    }

    static void setOfflineEnergy(UUID id, int value) {
        Entry found = store.players.get(id);
        if (found != null) {
            found.energy = value;
            dirty = true;
        }
    }

    static int energy(ServerPlayer player) {
        Integer value = entry(player).energy;
        return value != null ? value : Config.getInt("energy.starting-energy", 5);
    }

    static void setEnergy(ServerPlayer player, int value) {
        entry(player).energy = Math.max(0, Math.min(Config.getInt("energy.max-energy", 10), value));
        dirty = true;
        GemItems.refresh(player);
        Network.sendGemData(player);
        if (entry(player).energy == 0) {
            Progress.unlock(player, Achievement.SHATTERED);
        } else if (entry(player).energy == Config.getInt("energy.max-energy", 10)) {
            Progress.unlock(player, Achievement.OVERFLOWING);
        }
    }

    static void addEnergy(ServerPlayer player, int amount) {
        setEnergy(player, energy(player) + amount);
    }

    static int remainingSeconds(ServerPlayer player, String key) {
        long left = entry(player).cooldowns.getOrDefault(key, 0L) - System.currentTimeMillis();
        return left > 0 ? (int) Math.ceil(left / 1000.0) : 0;
    }

    static void startCooldown(ServerPlayer player, String key) {
        long millis = Config.getInt("abilities.cooldowns." + key, 10) * 1000L;
        millis = Math.round(millis * Stages.cooldownMultiplier(player) * DragonEgg.cooldownMultiplier(player));
        entry(player).cooldowns.put(key, System.currentTimeMillis() + millis);
        dirty = true;
    }

    static String extra(ServerPlayer player, String key) {
        return entry(player).extra.get(key);
    }

    static void setExtra(ServerPlayer player, String key, String value) {
        if (value == null) {
            entry(player).extra.remove(key);
        } else {
            entry(player).extra.put(key, value);
        }
        dirty = true;
    }

    static void clearCooldowns(ServerPlayer player) {
        entry(player).cooldowns.clear();
        dirty = true;
    }

    /** On unless the player turned it off, as in the plugin. */
    static boolean clickActivation(ServerPlayer player) {
        return !Boolean.FALSE.equals(entry(player).clickActivation);
    }

    static boolean toggleClickActivation(ServerPlayer player) {
        boolean enabled = !clickActivation(player);
        entry(player).clickActivation = enabled;
        dirty = true;
        return enabled;
    }

    static boolean smpStarted() {
        return !store.smpStopped && (store.smpStarted || Config.getBoolean("smp.started", false));
    }

    static int season() {
        return store.season;
    }

    /** Puts every player, online or not, back to how they were before the SMP started. */
    static void stopSmp() {
        store.smpStarted = false;
        store.smpStopped = true;
        store.season++;
        for (Entry entry : store.players.values()) {
            entry.energy = null;
            entry.receivedFirstGem = false;
            entry.stashedGems = null;
            entry.cooldowns.clear();
            // "projection" is what returns an offline Astra user from spectator.
            entry.extra.keySet().removeIf(key -> !key.equals("projection"));
        }
        save();
    }

    static void startSmp() {
        store.smpStarted = true;
        store.smpStopped = false;
        dirty = true;
    }

    static boolean receivedFirstGem(ServerPlayer player) {
        return entry(player).receivedFirstGem;
    }

    static void markFirstGem(ServerPlayer player) {
        entry(player).receivedFirstGem = true;
        dirty = true;
    }

    /** Written to disk at once, so a crash on the death screen cannot lose the gem. */
    static void stashGems(ServerPlayer player, List<String> gems) {
        entry(player).stashedGems = gems;
        save();
    }

    static List<String> takeStashedGems(ServerPlayer player) {
        List<String> gems = entry(player).stashedGems;
        if (gems == null) {
            return List.of();
        }
        entry(player).stashedGems = null;
        dirty = true;
        return gems;
    }

    /** Input to slot, or null while the player uses the config defaults. */
    static Map<String, String> bindings(ServerPlayer player) {
        return entry(player).bindings;
    }

    static void setBindings(ServerPlayer player, Map<String, String> bindings) {
        entry(player).bindings = bindings;
        dirty = true;
    }

    static boolean trusts(ServerPlayer owner, ServerPlayer other) {
        return entry(owner).trusted.contains(other.getUUID());
    }

    static void setTrusted(ServerPlayer owner, ServerPlayer other, boolean trusted) {
        if (trusted) {
            entry(owner).trusted.add(other.getUUID());
        } else {
            entry(owner).trusted.remove(other.getUUID());
        }
        dirty = true;
    }
}
