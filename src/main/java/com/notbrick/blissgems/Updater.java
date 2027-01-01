package com.notbrick.blissgems;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;

/**
 * Downloads the newest release of the configured GitHub repo. The running jar is only
 * replaced as the server process exits, so the new version loads on the next start.
 */
final class Updater {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private static boolean running;
    private static int staged;

    /** Checks off the server thread. The report callback is also called off it. */
    static void check(Consumer<String> report) {
        CompletableFuture.runAsync(() -> {
            try {
                report.accept(update());
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                BlissGems.LOG.warn("Update check failed", e);
                report.accept("Update check failed: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** The N in a version like 5.0.1+build.N, or 0 for a jar that wasn't built by the release workflow. */
    static int currentBuild() {
        String version = mod().getMetadata().getVersion().getFriendlyString();
        int at = version.indexOf("+build.");
        try {
            return at < 0 ? 0 : Integer.parseInt(version.substring(at + "+build.".length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static ModContainer mod() {
        return FabricLoader.getInstance().getModContainer("blissgems").orElseThrow();
    }

    private static String update() throws IOException, InterruptedException, GeneralSecurityException {
        synchronized (Updater.class) {
            if (running) {
                return "An update check is already running.";
            }
            running = true;
        }
        try {
            ModOrigin origin = mod().getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH || !Files.isRegularFile(origin.getPaths().get(0))) {
                return "Cannot update: the mod is not running from a jar file.";
            }
            Path current = origin.getPaths().get(0);
            String repo = Config.getString("auto-update.repo", "notbrick/blissgems-fabric-serveronly-port");
            HttpResponse<String> response = HTTP.send(
                    request("https://api.github.com/repos/" + repo + "/releases/latest"),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return "No releases found on " + repo + " yet.";
            }
            if (response.statusCode() != 200) {
                return "GitHub answered " + response.statusCode() + ", try again later.";
            }
            JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
            String tag = release.get("tag_name").getAsString();
            if (!tag.matches("build-\\d{1,9}")) {
                return "The latest release (" + tag + ") is not a build-<number> release.";
            }
            int latest = Integer.parseInt(tag.substring("build-".length()));
            if (latest <= currentBuild()) {
                return "Already up to date (build " + currentBuild() + ").";
            }
            if (latest == staged) {
                return "Build " + latest + " is downloaded, restart the server to use it.";
            }
            for (JsonElement element : release.getAsJsonArray("assets")) {
                JsonObject asset = element.getAsJsonObject();
                String name = asset.get("name").getAsString();
                if (name.endsWith(".jar") && !name.endsWith("-sources.jar")) {
                    stage(asset, current);
                    staged = latest;
                    return "Downloaded build " + latest + ", restart the server to use it.";
                }
            }
            return "Release " + tag + " has no jar.";
        } finally {
            synchronized (Updater.class) {
                running = false;
            }
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "BlissGems-updater")
                .timeout(Duration.ofSeconds(60))
                .build();
    }

    private static Path pending;
    private static boolean hooked;

    private static void stage(JsonObject asset, Path current)
            throws IOException, InterruptedException, GeneralSecurityException {
        Path folder = FabricLoader.getInstance().getConfigDir().resolve("blissgems").resolve("update");
        Files.createDirectories(folder);
        Path part = folder.resolve("blissgems.jar.part");
        HttpResponse<Path> response = HTTP.send(request(asset.get("browser_download_url").getAsString()),
                HttpResponse.BodyHandlers.ofFile(part));
        if (response.statusCode() != 200 || Files.size(part) != asset.get("size").getAsLong()) {
            throw new IOException("the download was incomplete");
        }
        JsonElement digest = asset.get("digest");
        if (digest != null && !digest.isJsonNull() && digest.getAsString().startsWith("sha256:")) {
            String hash = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(part)));
            if (!digest.getAsString().equalsIgnoreCase("sha256:" + hash)) {
                throw new IOException("the download does not match its checksum");
            }
        }
        try (ZipFile zip = new ZipFile(part.toFile())) {
            if (zip.getEntry("fabric.mod.json") == null) {
                throw new IOException("the download is not a Fabric mod");
            }
        }
        Path ready = folder.resolve("blissgems.jar");
        Files.move(part, ready, StandardCopyOption.REPLACE_EXISTING);
        pending = ready;
        if (!hooked) {
            hooked = true;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> install(current), "BlissGems update"));
        }
    }

    private static void install(Path current) {
        try {
            byte[] jar = Files.readAllBytes(pending);
            try {
                Files.move(pending, current, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException locked) {
                // Windows will not replace an open jar, but usually lets it be overwritten.
                Files.write(current, jar);
                Files.delete(pending);
            }
        } catch (IOException e) {
            System.err.println("[BlissGems] Could not install the update, copy " + pending
                    + " over " + current + " by hand: " + e);
        }
    }
}
