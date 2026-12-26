package dev.xoperr.blissgems;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** config/blissgems.properties. Defaults are the plugin's config.yml values. */
final class Settings {
    private static final Properties VALUES = new Properties();

    private static final Map<String, String> DEFAULTS = Map.ofEntries(
            Map.entry("energy.starting", "10"),
            Map.entry("energy.max", "10"),
            Map.entry("energy.gain-on-kill", "1"),
            Map.entry("energy.loss-on-death", "1"),
            Map.entry("cooldown.puff-dash", "5"),
            Map.entry("cooldown.puff-breezy-bash", "10"),
            Map.entry("cooldown.puff-group-bash", "30"),
            Map.entry("cooldown.puff-updraft", "10"),
            Map.entry("cooldown.puff-launch", "15"),
            Map.entry("puff.dash.power", "3.2"),
            Map.entry("puff.dash.vertical", "0.18"),
            Map.entry("puff.dash.damage", "2.0"),
            Map.entry("puff.group-bash.radius", "10.0"),
            Map.entry("puff.group-bash.knockback", "2.5"),
            Map.entry("puff.updraft.radius", "6.0"),
            Map.entry("puff.updraft.velocity", "3.2"),
            Map.entry("puff.tier1.double-jump-velocity", "0.6"),
            Map.entry("puff.tier2.double-jump-velocity", "0.8"),
            Map.entry("puff.tier1.launch-velocity", "3.5"),
            Map.entry("puff.tier2.launch-velocity", "4.5"));

    static void load() {
        VALUES.putAll(DEFAULTS);
        Path file = FabricLoader.getInstance().getConfigDir().resolve("blissgems.properties");
        try {
            if (Files.exists(file)) {
                try (Reader in = Files.newBufferedReader(file)) {
                    VALUES.load(in);
                }
            } else {
                try (Writer out = Files.newBufferedWriter(file)) {
                    VALUES.store(out, "BlissGems");
                }
            }
        } catch (IOException e) {
            BlissGems.LOG.warn("Could not read or write {}", file, e);
        }
    }

    static double getDouble(String key) {
        try {
            return Double.parseDouble(VALUES.getProperty(key, DEFAULTS.get(key)).trim());
        } catch (NumberFormatException e) {
            return Double.parseDouble(DEFAULTS.get(key));
        }
    }

    static int getInt(String key) {
        return (int) getDouble(key);
    }
}
