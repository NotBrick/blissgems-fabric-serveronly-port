package com.notbrick.blissgems;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.yaml.snakeyaml.Yaml;

/**
 * Turns config/blissgems/recipes.yml into a data pack in the world folder, then reloads if it changed.
 * Vanilla clients can use the recipes like any others.
 */
final class Recipes {
    /** Only items that do something here, so nobody spends materials on a dud. */
    private static final Set<String> WORKING = Set.of("gem_fragment", "gem_trader", "gem_upgrader", "energy_bottle");

    static void apply(MinecraftServer server) {
        try {
            Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("blissgems_recipes");
            if (write(pack, build())) {
                BlissGems.LOG.info("Recipes changed, reloading data packs");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
            }
        } catch (IOException | RuntimeException e) {
            BlissGems.LOG.error("Could not set up the BlissGems recipes", e);
        }
    }

    /** File path inside the pack to file contents. */
    private static Map<String, String> build() throws IOException {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("blissgems").resolve("recipes.yml");
        if (!Files.exists(file)) {
            try (InputStream bundled = Recipes.class.getResourceAsStream("/recipes.yml")) {
                Files.createDirectories(file.getParent());
                Files.write(file, bundled.readAllBytes());
            }
        }
        Map<String, String> files = new LinkedHashMap<>();
        Map<?, ?> root = new Yaml().load(Files.readString(file));
        if (!Config.getBoolean("crafting.enabled", true) || root == null || Boolean.FALSE.equals(root.get("enabled"))
                || !(root.get("recipes") instanceof Map<?, ?> recipes)) {
            return files;
        }
        for (Map.Entry<?, ?> entry : recipes.entrySet()) {
            String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
            if (!(entry.getValue() instanceof Map<?, ?> recipe) || Boolean.FALSE.equals(recipe.get("enabled"))) {
                continue;
            }
            String json = recipe(key, recipe);
            if (json != null) {
                files.put("data/blissgems/recipe/" + key.replaceAll("[^a-z0-9_]", "_") + ".json", json);
            }
        }
        if (!files.isEmpty()) {
            files.put("pack.mcmeta",
                    "{\"pack\":{\"description\":\"BlissGems recipes\",\"min_format\":121,\"max_format\":121}}");
        }
        return files;
    }

    private static String recipe(String name, Map<?, ?> recipe) {
        String result = String.valueOf(recipe.get("result"));
        if (!WORKING.contains(result)) {
            BlissGems.LOG.info("Recipe '{}' is off until {} is ported", name, result);
            return null;
        }
        if (!(recipe.get("shape") instanceof List<?> shape) || !(recipe.get("ingredients") instanceof Map<?, ?> in)) {
            BlissGems.LOG.warn("Recipe '{}' needs a shape and ingredients", name);
            return null;
        }
        Map<String, String> ingredients = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : in.entrySet()) {
            String item = String.valueOf(entry.getValue()).toLowerCase(Locale.ROOT);
            // Custom ingredients cannot be matched by a plain data pack recipe.
            if (item.startsWith("blissgems:") || !BuiltInRegistries.ITEM.containsKey(Identifier.withDefaultNamespace(item))) {
                BlissGems.LOG.warn("Recipe '{}': unsupported ingredient {}", name, item);
                return null;
            }
            ingredients.put(String.valueOf(entry.getKey()), "minecraft:" + item);
        }
        Object amount = recipe.get("amount");
        Map<String, Object> output = GemItems.recipeResult(result);
        if (output == null) {
            return null;
        }
        output.put("count", amount instanceof Number number ? Math.max(1, number.intValue()) : 1);
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", "minecraft:crafting_shaped");
        json.put("pattern", new ArrayList<>(shape));
        json.put("key", ingredients);
        json.put("result", output);
        return new Gson().toJson(json);
    }

    /** True if anything on disk changed. */
    private static boolean write(Path pack, Map<String, String> files) throws IOException {
        boolean changed = false;
        if (Files.exists(pack)) {
            List<Path> existing;
            try (Stream<Path> walk = Files.walk(pack)) {
                existing = walk.filter(Files::isRegularFile).toList();
            }
            for (Path path : existing) {
                if (!files.containsKey(pack.relativize(path).toString().replace('\\', '/'))) {
                    Files.delete(path);
                    changed = true;
                }
            }
        }
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path path = pack.resolve(entry.getKey());
            if (!Files.exists(path) || !Files.readString(path, StandardCharsets.UTF_8).equals(entry.getValue())) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, entry.getValue());
                changed = true;
            }
        }
        return changed;
    }
}
