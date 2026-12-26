package dev.xoperr.blissgems;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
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
    }

    private static final class Store {
        Map<UUID, Entry> players = new HashMap<>();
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

    static int energy(ServerPlayer player) {
        Integer value = entry(player).energy;
        return value != null ? value : Settings.getInt("energy.starting");
    }

    static void setEnergy(ServerPlayer player, int value) {
        entry(player).energy = Math.max(0, Math.min(Settings.getInt("energy.max"), value));
        dirty = true;
        GemItems.refresh(player);
        Network.sendGemData(player);
    }

    static void addEnergy(ServerPlayer player, int amount) {
        setEnergy(player, energy(player) + amount);
    }

    static int remainingSeconds(ServerPlayer player, String key) {
        long left = entry(player).cooldowns.getOrDefault(key, 0L) - System.currentTimeMillis();
        return left > 0 ? (int) Math.ceil(left / 1000.0) : 0;
    }

    static void startCooldown(ServerPlayer player, String key) {
        entry(player).cooldowns.put(key, System.currentTimeMillis() + Settings.getInt("cooldown." + key) * 1000L);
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
