package com.notbrick.blissgems;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import org.yaml.snakeyaml.Yaml;

/** config/blissgems/config.yml, the same layout as the plugin's. Missing keys use the bundled values. */
final class Config {
    private static Map<?, ?> values = Map.of();
    private static Map<?, ?> defaults = Map.of();

    /** Returns false, keeping the previous values, if the file cannot be read. */
    static boolean load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("blissgems").resolve("config.yml");
        try (InputStream bundled = Config.class.getResourceAsStream("/config.yml")) {
            byte[] bytes = bundled.readAllBytes();
            defaults = new Yaml().load(new String(bytes, StandardCharsets.UTF_8));
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.write(file, bytes);
            }
            try (Reader in = Files.newBufferedReader(file)) {
                Map<?, ?> loaded = new Yaml().load(in);
                values = loaded != null ? loaded : Map.of();
            }
            overrides.clear();
            if (Files.exists(overridesFile())) {
                Map<String, Object> saved = new Yaml().load(Files.readString(overridesFile()));
                if (saved != null) {
                    overrides.putAll(saved);
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            BlissGems.LOG.error("Could not load {}", file, e);
            return false;
        }
    }

    private static Object find(Map<?, ?> root, String path) {
        Object node = root;
        for (String part : path.split("\\.")) {
            if (!(node instanceof Map<?, ?> map)) {
                return null;
            }
            node = map.get(part);
        }
        return node;
    }

    /** Changes made in game, kept in their own file so config.yml keeps its comments. */
    private static final Map<String, Object> overrides = new LinkedHashMap<>();

    private static Path overridesFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("blissgems").resolve("overrides.yml");
    }

    static void set(String path, Object value) {
        overrides.put(path, value);
        try {
            Files.writeString(overridesFile(), new Yaml().dump(overrides));
        } catch (IOException e) {
            BlissGems.LOG.error("Could not save {}", overridesFile(), e);
        }
    }

    private static Object get(String path) {
        if (overrides.containsKey(path)) {
            return overrides.get(path);
        }
        Object value = find(values, path);
        return value != null ? value : find(defaults, path);
    }

    static double getDouble(String path, double fallback) {
        return get(path) instanceof Number number ? number.doubleValue() : fallback;
    }

    static int getInt(String path, int fallback) {
        return get(path) instanceof Number number ? number.intValue() : fallback;
    }

    static boolean getBoolean(String path, boolean fallback) {
        return get(path) instanceof Boolean bool ? bool : fallback;
    }

    static Map<String, String> getStrings(String path) {
        Map<String, String> result = new LinkedHashMap<>();
        if (get(path) instanceof Map<?, ?> map) {
            map.forEach((key, value) -> result.put(String.valueOf(key), String.valueOf(value)));
        }
        overrides.forEach((key, value) -> {
            if (key.startsWith(path + ".")) {
                result.put(key.substring(path.length() + 1), String.valueOf(value));
            }
        });
        return result;
    }

    static List<Map<String, String>> getMaps(String path) {
        List<Map<String, String>> result = new java.util.ArrayList<>();
        if (get(path) instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, String> entry = new LinkedHashMap<>();
                    map.forEach((key, value) -> entry.put(String.valueOf(key), String.valueOf(value)));
                    result.add(entry);
                }
            }
        }
        return result;
    }

    static String getString(String path, String fallback) {
        Object value = get(path);
        return value != null ? value.toString() : fallback;
    }

    static List<String> getList(String path) {
        return get(path) instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
    }

    /**
     * Sends a line from the messages section with the prefix, filling {name} placeholders.
     * Returns false if there is no such message.
     */
    static boolean send(ServerPlayer player, String key, Object... replacements) {
        Object message = get("messages." + key);
        if (message == null || message.toString().isBlank()) {
            return false;
        }
        String text = message.toString();
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace("{" + replacements[i] + "}", String.valueOf(replacements[i + 1]));
        }
        Object prefix = get("messages.prefix");
        String line = (prefix != null ? prefix : "&5&lBlissGems &8\u00bb&r") + " &f" + text;
        player.sendSystemMessage(Text.legacy(line.replaceAll("&(?=[0-9a-fk-orA-FK-OR])", "\u00a7"), null));
        return true;
    }
}
