package com.notbrick.blissgems;

import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Port of GemRitualManager's animations: the gem choosing, Restoration and the Revive Beacon. */
final class Rituals {
    /** Length of the gem choosing animation. */
    private static final int GEM_TICKS = 240;
    private static final Set<UUID> RUNNING = new HashSet<>();

    static boolean running(ServerPlayer player) {
        return RUNNING.contains(player.getUUID());
    }

    /** Goes up to abandon the animations already playing. */
    private static int epoch;

    static void clear() {
        RUNNING.clear();
    }

    static void cancel() {
        epoch++;
        RUNNING.clear();
    }

    private static int color(String type) {
        return switch (type) {
            case "astra" -> 0x6A0BB8;
            case "fire" -> 0xFF5555;
            case "flux" -> 0x55FFFF;
            case "life" -> 0x55FF55;
            case "speed" -> 0xFFFF55;
            case "strength" -> 0xAA0000;
            case "wealth" -> 0xFFAA00;
            default -> 0xFFFFFF;
        };
    }

    // ---- choosing a gem ----

    /**
     * Gems orbit the player, the chosen one rises and the rest sink, then the pillar and burst.
     * Visual only: the caller hands over the item.
     */
    static void gem(ServerPlayer player, String winner, int tier) {
        UUID id = player.getUUID();
        if (!RUNNING.add(id)) {
            return;
        }
        MinecraftServer server = Fx.level(player).getServer();
        Vec3 origin = player.position();
        int color = color(winner);
        List<String> types = new ArrayList<>(Lifecycle.enabledGems());
        if (!types.contains(winner)) {
            types.add(winner);
        }
        types.removeIf(type -> !GemItems.ids().contains(type + "_gem_t" + tier));
        List<String> shown = new ArrayList<>();
        List<Entity> displays = new ArrayList<>();
        Fx.effect(player, MobEffects.SLOW_FALLING, 300, 0, false, false);
        Fx.effect(player, MobEffects.LEVITATION, 40, 1, false, false);
        ServerLevel start = Fx.level(player);
        for (int i = 0; i < types.size(); i++) {
            Entity display = Displays.spawn(start, ring(origin, 2.5, 1.5, i, types.size(), 0),
                    GemItems.create(types.get(i) + "_gem_t" + tier, 10), 0.7f);
            if (display != null) {
                display.setGlowingTag(true);
                displays.add(display);
                shown.add(types.get(i));
            }
        }
        int[] age = {-1};
        int started = epoch;
        Scheduler.every(1, () -> {
            int tick = ++age[0];
            if (started != epoch) {
                displays.forEach(Displays::remove);
                return false;
            }
            ServerPlayer now = server.getPlayerList().getPlayer(id);
            // Displays cannot follow through a portal, so they are dropped there.
            boolean left = now == null || Fx.level(now) != start;
            if (now == null || tick >= GEM_TICKS) {
                displays.forEach(Displays::remove);
                RUNNING.remove(id);
                return false;
            }
            if (left || tick >= 120) {
                displays.forEach(Displays::remove);
                displays.clear();
            }
            ServerLevel level = Fx.level(now);
            Vec3 at = now.position();
            if (tick < 80) {
                orbit(displays, at, tick);
                if (tick % 10 == 0) {
                    Fx.sound(now, "block.amethyst_block.chime", 0.6, 1.0 + tick / 80.0);
                }
            } else if (tick < 120) {
                select(level, now, displays, shown, winner, (tick - 80) / 40.0, tick - 80);
            }
            if (tick == 120) {
                Fx.sound(now, "entity.player.levelup", 1.0, 1.5);
                Fx.sound(now, "block.beacon.activate", 0.8, 1.8);
            }
            if (tick >= 120 && tick < 140) {
                expandingRing(level, origin, color, (tick - 120) / 20.0 * 5, tick - 120);
            }
            if (tick >= 140 && tick < 180) {
                spiral(level, origin, color, (tick - 140) / 40.0, tick - 140);
            }
            if (tick == 180) {
                burst(level, origin, color);
            }
            if (tick >= 180 && tick < 200) {
                converge(level, origin, color, (tick - 180) / 20.0);
            }
            if (tick == 200) {
                finish(level, now, color);
            }
            if (tick >= 200) {
                double angle = (tick - 200) / 40.0 * Math.PI * 4;
                Vec3 spot = now.position().add(Math.cos(angle) * 1.5, 1.5, Math.sin(angle) * 1.5);
                Fx.particles(level, Fx.dust(color, 1.0), spot, 3, 0.1, 0.1, 0.1, 0);
                Fx.particles(level, "end_rod", spot, 1, 0, 0, 0, 0.01);
            }
            return true;
        });
    }

    private static Vec3 ring(Vec3 center, double radius, double height, int index, int count, double turn) {
        double angle = turn + index * Math.PI * 2 / count;
        return center.add(Math.cos(angle) * radius, height, Math.sin(angle) * radius);
    }

    private static Quaternionf spin(int degrees) {
        return new Quaternionf().rotationY((float) Math.toRadians(degrees % 360));
    }

    private static void orbit(List<Entity> displays, Vec3 at, int tick) {
        double height = 1.5 + Math.sin(tick / 10.0) * 0.3;
        for (int i = 0; i < displays.size(); i++) {
            Entity display = displays.get(i);
            Vec3 to = ring(at, 2.5, height, i, displays.size(), tick / 20.0 * Math.PI);
            display.setPos(to.x, to.y, to.z);
            Displays.transform(display, spin(tick * 5), 0.7f);
        }
    }

    private static void select(ServerLevel level, ServerPlayer player, List<Entity> displays, List<String> shown,
                               String winner, double progress, int tick) {
        for (int i = 0; i < displays.size(); i++) {
            Entity display = displays.get(i);
            boolean chosen = shown.get(i).equals(winner);
            Vec3 from = ring(player.position(), 2.5, 1.5, i, displays.size(), 0);
            Vec3 to = chosen ? player.position().add(0, 1.5, 0) : from.add(0, -3, 0);
            Vec3 at = from.lerp(to, progress);
            display.setPos(at.x, at.y, at.z);
            Displays.transform(display, spin(tick * (chosen ? 15 : 3)), chosen ? 1.0f : 0.7f);
            if (chosen) {
                Fx.particles(level, "firework", at, 3, 0.1, 0.1, 0.1, 0.05);
                Fx.particles(level, "totem_of_undying", at, 2, 0.1, 0.1, 0.1, 0.01);
            }
        }
        if (tick % 5 == 0) {
            Fx.sound(player, "block.enchantment_table.use", 0.7, 1.0 + progress);
        }
    }

    private static void expandingRing(ServerLevel level, Vec3 origin, int color, double radius, int tick) {
        for (int i = 0; i < 32; i++) {
            Vec3 at = ring(origin, radius, 0.1, i, 32, 0);
            Fx.particles(level, Fx.dust(color, 1.5), at, 3, 0.1, 0.1, 0.1, 0);
            Fx.particles(level, "end_rod", at, 1, 0, 0, 0, 0.01);
        }
        if (tick % 5 == 0) {
            Fx.sound(level, origin, "block.enchantment_table.use", 0.5, 1.5);
        }
    }

    private static void spiral(ServerLevel level, Vec3 origin, int color, double progress, int tick) {
        double height = progress * 5;
        for (int i = 0; i < 3; i++) {
            Vec3 at = ring(origin, 1.5 * (1 - progress * 0.5), height, i, 3, progress * Math.PI * 6);
            Fx.particles(level, Fx.dust(color, 1.8), at, 5, 0.1, 0.1, 0.1, 0);
            Fx.particles(level, "enchant", at, 8, 0.2, 0.2, 0.2, 0.5);
            Fx.particles(level, "end_rod", at, 2, 0.1, 0.1, 0.1, 0.02);
        }
        for (double y = 0; y <= height; y += 0.3) {
            Fx.particles(level, Fx.dust(color, 0.8), origin.add(0, y, 0), 2, 0.15, 0.1, 0.15, 0);
        }
        if (tick % 10 == 0) {
            Fx.sound(level, origin, "block.bell.use", 0.7, 1.0 + progress);
            Fx.sound(level, origin, "block.amethyst_block.chime", 0.5, 1.5);
        }
    }

    private static void burst(ServerLevel level, Vec3 origin, int color) {
        Vec3 top = origin.add(0, 5, 0);
        Fx.particles(level, Fx.dust(color, 2.5), top, 200, 1.5, 1.5, 1.5, 0);
        Fx.particles(level, "firework", top, 100, 1.0, 1.0, 1.0, 0.2);
        Fx.particles(level, "totem_of_undying", top, 80, 1.2, 1.2, 1.2, 0.1);
        Fx.particles(level, "end_rod", top, 60, 1.5, 1.5, 1.5, 0.15);
        Fx.particles(level, "enchant", top, 150, 2.0, 2.0, 2.0, 1.0);
        for (double y = 0; y <= 10; y += 0.2) {
            Fx.particles(level, Fx.dust(color, 1.5), origin.add(0, y, 0), 8, 0.2, 0.1, 0.2, 0);
            Fx.particles(level, "end_rod", origin.add(0, y, 0), 3, 0.15, 0.1, 0.15, 0.02);
        }
        Fx.sound(level, origin, "item.totem.use", 1.0, 1.0);
        Fx.sound(level, origin, "entity.ender_dragon.growl", 0.6, 2.0);
        Fx.sound(level, origin, "block.beacon.activate", 1.0, 1.5);
        Fx.sound(level, origin, "block.end_portal.spawn", 0.5, 1.5);
    }

    private static void converge(ServerLevel level, Vec3 origin, int color, double progress) {
        for (int i = 0; i < 10; i++) {
            Vec3 at = origin.add(ThreadLocalRandom.current().nextDouble(-1.5, 1.5), 5 - progress * 4.5,
                    ThreadLocalRandom.current().nextDouble(-1.5, 1.5));
            Fx.particles(level, Fx.dust(color, 1.2), at, 1, 0, 0, 0, 0);
            Fx.particles(level, "end_rod", at, 1, 0, 0, 0, 0.01);
        }
    }

    private static void finish(ServerLevel level, ServerPlayer player, int color) {
        Vec3 center = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(color, 2.0), center, 150, 0.8, 1.0, 0.8, 0);
        Fx.particles(level, "totem_of_undying", center, 50, 0.5, 0.8, 0.5, 0.1);
        Fx.particles(level, "enchant", center, 100, 0.6, 1.0, 0.6, 0.8);
        Fx.particles(level, "firework", center, 30, 0.5, 0.5, 0.5, 0.1);
        Fx.particles(level, "happy_villager", center, 40, 0.6, 0.8, 0.6, 0);
        for (int i = 0; i < 36; i++) {
            Vec3 at = ring(center, 2, 0, i, 36, 0);
            Fx.particles(level, Fx.dust(color, 1.5), at, 5, 0.1, 0.1, 0.1, 0);
            Fx.particles(level, "end_rod", at, 2, 0, 0, 0, 0.05);
        }
        Fx.sound(player, "entity.player.levelup", 1.0, 1.0);
        Fx.sound(player, "block.bell.use", 1.0, 2.0);
        Fx.sound(player, "block.enchantment_table.use", 1.0, 2.0);
        Fx.effect(player, MobEffects.GLOWING, 60, 0, false, false);
    }

    // ---- restoration ----

    /**
     * The storm that gathers before a gem is reforged, the choosing, and the finale.
     * Returns how many ticks until the caller should hand over the gem.
     */
    static int restoration(ServerPlayer player, String type, int tier) {
        int buildUp = Math.max(20, Config.getInt("restoration.build-up-ticks", 120));
        double radius = Config.getDouble("restoration.witness-radius", 12);
        double power = Config.getDouble("restoration.witness-launch-power", 1.4);
        ServerLevel level = Fx.level(player);
        MinecraftServer server = level.getServer();
        UUID id = player.getUUID();
        Vec3 origin = player.position();
        // Weather is only touched if it was clear, so an existing storm is never cut short.
        boolean weather = Config.getBoolean("restoration.control-weather", true) && !level.isRaining();
        if (weather) {
            weather(level, "thunder " + (buildUp + 300) / 20 + "s");
        }
        int[] age = {-1};
        int started = epoch;
        Scheduler.every(1, () -> {
            int tick = ++age[0];
            if (started != epoch) {
                endWeather(level, weather);
                return false;
            }
            ServerPlayer now = server.getPlayerList().getPlayer(id);
            if (tick < buildUp) {
                if (now == null) {
                    endWeather(level, weather);
                    return false;
                }
                gather(level, origin, (double) tick / buildUp, tick);
                return true;
            }
            if (tick == buildUp && now != null) {
                lightning(level, now.position());
                gem(now, type, tier);
            }
            if (tick < buildUp + 210) {
                return true;
            }
            finale(level, now != null && Fx.level(now) == level ? now.position() : origin, now, radius, power);
            endWeather(level, weather);
            return false;
        });
        return buildUp + 200;
    }

    private static void gather(ServerLevel level, Vec3 origin, double progress, int tick) {
        int gap = Math.max(10, (int) (160 * (1 - progress)));
        if (tick % gap == 0) {
            double spread = 14 * (1 - progress) + 2;
            double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            lightning(level, origin.add(Math.cos(angle) * spread, 0, Math.sin(angle) * spread));
            Fx.sound(level, origin, "entity.lightning_bolt.thunder", 1.0, 0.8 + progress * 0.6);
        }
        if (tick % 2 == 0) {
            double angle = tick / 6.0;
            double radius = 3 * (1 - progress) + 0.5;
            Vec3 at = origin.add(Math.cos(angle) * radius, (tick % 40) / 10.0, Math.sin(angle) * radius);
            Fx.particles(level, "large_smoke", at, 3, 0.2, 0.2, 0.2, 0.01);
            Fx.particles(level, "electric_spark", at, 2, 0.2, 0.2, 0.2, 0.05);
        }
    }

    private static void finale(ServerLevel level, Vec3 center, ServerPlayer player, double radius, double power) {
        lightning(level, center);
        Fx.sound(level, center, "entity.lightning_bolt.thunder", 1.5, 0.6);
        Fx.sound(level, center, "item.totem.use", 1.0, 0.8);
        Fx.particles(level, "explosion_emitter", center, 3, 1.0, 0.5, 1.0, 0);
        Fx.particles(level, flash(0xFFFFFFFF), center, 5, 0.5, 0.5, 0.5, 0);
        for (ServerPlayer witness : Fx.players(level, center, radius)) {
            if (witness == player) {
                continue;
            }
            Vec3 away = witness.position().subtract(center);
            if (away.lengthSqr() < 0.01) {
                away = witness.getLookAngle().scale(-1);
            }
            away = away.normalize().scale(power);
            Fx.velocity(witness, new Vec3(away.x, 0.6, away.z));
            Fx.soundTo(witness, "entity.generic.explode", 1.0, 1.2);
        }
    }

    @SuppressWarnings("unchecked")
    private static ParticleOptions flash(int argb) {
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.withDefaultNamespace("flash"));
        return ColorParticleOption.create((ParticleType<ColorParticleOption>) type, argb);
    }

    /** A bolt that only flashes: no fire, no damage. */
    private static void lightning(ServerLevel level, Vec3 at) {
        Entity entity = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("lightning_bolt"))
                .create(level, EntitySpawnReason.TRIGGERED);
        if (entity instanceof LightningBolt bolt) {
            bolt.setVisualOnly(true);
            bolt.setPos(at.x, at.y, at.z);
            level.addFreshEntity(bolt);
        }
    }

    private static void weather(ServerLevel level, String arguments) {
        MinecraftServer server = level.getServer();
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), "weather " + arguments);
    }

    private static void endWeather(ServerLevel level, boolean changed) {
        if (changed) {
            weather(level, "clear");
        }
    }

    // ---- revive beacon ----

    /** A golden ring, a pillar into the sky, a burst and three orbiting lights. */
    static void reviveBeacon(ServerPlayer player, Vec3 at) {
        ServerLevel level = Fx.level(player);
        Fx.effect(player, MobEffects.SLOW_FALLING, 100, 0, false, false);
        int gold = 0xFFD700;
        int[] age = {-1};
        Scheduler.every(1, () -> {
            int tick = ++age[0];
            if (tick < 20) {
                for (int i = 0; i < 32; i++) {
                    Vec3 spot = ring(at, tick / 20.0 * 6, 0.1, i, 32, 0);
                    Fx.particles(level, Fx.dust(gold, 2.0), spot, 5, 0.1, 0.1, 0.1, 0);
                    Fx.particles(level, "totem_of_undying", spot, 2, 0, 0, 0, 0.02);
                }
                if (tick % 5 == 0) {
                    Fx.sound(level, at, "block.beacon.ambient", 0.7, 1.5);
                }
            } else if (tick < 50) {
                double progress = (tick - 20) / 30.0;
                for (double y = 0; y <= progress * 8; y += 0.3) {
                    Fx.particles(level, Fx.dust(gold, 1.5), at.add(0, y, 0), 3, 0.2, 0.1, 0.2, 0);
                    Fx.particles(level, "totem_of_undying", at.add(0, y, 0), 1, 0.1, 0.1, 0.1, 0.01);
                }
                if ((tick - 20) % 10 == 0) {
                    Fx.sound(level, at, "block.beacon.power_select", 0.8, 1.0 + progress);
                }
            }
            if (tick == 50) {
                Vec3 top = at.add(0, 8, 0);
                Fx.particles(level, Fx.dust(gold, 3.0), top, 300, 2.0, 2.0, 2.0, 0);
                Fx.particles(level, "totem_of_undying", top, 150, 1.5, 1.5, 1.5, 0.15);
                Fx.particles(level, "firework", top, 80, 1.0, 1.0, 1.0, 0.2);
                Fx.particles(level, "end_rod", top, 100, 2.0, 2.0, 2.0, 0.2);
                for (double y = 0; y <= 20; y += 0.2) {
                    Fx.particles(level, Fx.dust(gold, 2.0), at.add(0, y, 0), 12, 0.3, 0.1, 0.3, 0);
                    Fx.particles(level, "totem_of_undying", at.add(0, y, 0), 3, 0.2, 0.1, 0.2, 0.03);
                }
                Fx.sound(level, at, "block.beacon.activate", 1.5, 1.0);
                Fx.sound(level, at, "item.totem.use", 1.0, 1.2);
                Fx.sound(level, at, "entity.ender_dragon.growl", 0.5, 2.0);
            }
            if (tick >= 60) {
                double angle = (tick - 60) / 40.0 * Math.PI * 4;
                for (int i = 0; i < 3; i++) {
                    Vec3 spot = ring(at, 2, i * 2 + 1, i, 3, angle);
                    Fx.particles(level, Fx.dust(gold, 1.2), spot, 5, 0.1, 0.1, 0.1, 0);
                    Fx.particles(level, "totem_of_undying", spot, 1, 0, 0, 0, 0.01);
                }
            }
            return tick < 100;
        });
    }
}
