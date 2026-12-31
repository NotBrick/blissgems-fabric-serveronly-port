package com.notbrick.blissgems;

import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.util.ProblemReporter;
import net.minecraft.nbt.CompoundTag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class AstraGem extends Gem {
    private static final class Volley {
        final Deque<Entity> pending = new ArrayDeque<>();
        final Map<Entity, Integer> slot = new HashMap<>();
        Scheduler.Task task;
        int idle;
    }

    private record Projection(ServerLevel level, Vec3 origin, float yaw, float pitch, GameType mode,
                              Entity body, Scheduler.Task task) {
    }

    private record Soul(String type, Component name) {
    }

    private static int maxSouls() {
        return Config.getInt("abilities.soul-capture.max-souls", 2);
    }

    private final Map<UUID, Volley> volleys = new HashMap<>();
    private final Map<UUID, Integer> daggerStreak = new HashMap<>();
    private final Map<UUID, Projection> projections = new HashMap<>();
    private final Map<UUID, ServerPlayer> voids = new HashMap<>();
    private final Map<UUID, Scheduler.Task> voidTasks = new HashMap<>();
    private final Map<UUID, Long> fallImmuneUntil = new HashMap<>();
    private final Map<UUID, List<Soul>> souls = new HashMap<>();
    private final Map<UUID, Long> lastCapture = new HashMap<>();
    private int soulModifiers;

    AstraGem() {
        super("astra");
    }

    void register() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer serverPlayer && tryCapture(serverPlayer, entity)
                        ? InteractionResult.FAIL : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player instanceof ServerPlayer serverPlayer && hand == InteractionHand.MAIN_HAND
                        && tryCapture(serverPlayer, entity) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        switch (slot) {
            case PRIMARY -> daggers(player);
            case SECONDARY -> {
                // Pressing again always returns the soul.
                if (projections.containsKey(player.getUUID()) || Abilities.requireTier2(player, tier)) {
                    projection(player);
                }
            }
            case TERTIARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    drift(player);
                }
            }
            case QUATERNARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    dimensionalVoid(player);
                }
            }
            default -> { }
        }
    }

    // ---- Astral Daggers ----

    private void daggers(ServerPlayer player) {
        UUID id = player.getUUID();
        Volley existing = volleys.get(id);
        if (existing != null) {
            launch(player, existing);
            return;
        }
        if (!Abilities.canUse(player, "astra-daggers")) {
            return;
        }
        Volley volley = new Volley();
        ServerLevel level = Fx.level(player);
        ItemStack item = daggerItem();
        float scale = (float) Config.getDouble("abilities.astra-daggers.model-scale", 1.4);
        int count = Math.max(1, Math.min(5, Config.getInt("abilities.astra-daggers.count", 5)));
        for (int i = 0; i < count; i++) {
            Entity dagger = Displays.spawn(level, player.getEyePosition(), item.copy(), scale);
            if (dagger != null) {
                volley.slot.put(dagger, i);
                volley.pending.addLast(dagger);
            }
        }
        if (volley.pending.isEmpty()) {
            return;
        }
        volleys.put(id, volley);
        hover(player, volley);
        Fx.particles(level, "reverse_portal", player.getEyePosition(), 30, 0.5, 0.5, 0.5, 0.03);
        Fx.soundTo(player, "entity.illusioner.prepare_mirror", 1.0, 1.4);
        int timeout = Config.getInt("abilities.astra-daggers.hover-timeout-ticks", 600);
        volley.task = Scheduler.every(1, () -> {
            if (volleys.get(id) != volley) {
                return false;
            }
            if (player.hasDisconnected() || !player.isAlive()) {
                discard(id);
                return false;
            }
            hover(player, volley);
            if (++volley.idle >= timeout) {
                discard(id);
                Abilities.used(player, "astra-daggers");
                return false;
            }
            return true;
        });
        Abilities.announce(player, "Astral Daggers");
    }

    private static ItemStack daggerItem() {
        ItemStack item = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("echo_shard")));
        float model = Config.getInt("abilities.astra-daggers.model-data", 12350);
        item.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(List.of(model), List.of(), List.of(), List.of()));
        return item;
    }

    private void hover(ServerPlayer player, Volley volley) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : right.normalize();
        double distance = Config.getDouble("abilities.astra-daggers.hover-distance", 1.6);
        Vec3 forward = look.scale(distance);
        Vec3 side = right.scale(distance);
        Vec3 face = look.yRot((float) Math.PI);
        for (Entity dagger : volley.pending) {
            Vec3 offset = switch (volley.slot.getOrDefault(dagger, 0)) {
                case 1 -> side.scale(-1);
                case 2 -> side;
                case 3 -> forward.subtract(side);
                case 4 -> forward.add(side);
                default -> forward;
            };
            orient(dagger, face);
            dagger.setPos(eye.x + offset.x, eye.y + offset.y - 0.2, eye.z + offset.z);
        }
    }

    /** Points the dagger model's long axis along a direction. */
    private static void orient(Entity dagger, Vec3 direction) {
        float scale = (float) Config.getDouble("abilities.astra-daggers.model-scale", 1.4);
        double offset = Math.toRadians(Config.getDouble("abilities.astra-daggers.model-yaw-offset", 180.0));
        Vec3 d = direction.yRot((float) offset);
        if (d.lengthSqr() < 1.0E-6) {
            d = new Vec3(0, 0, 1);
        }
        Vector3f y = new Vector3f((float) d.x, (float) d.y, (float) d.z).normalize();
        Vector3f x = new Vector3f(0, 1, 0).cross(y);
        if (x.lengthSquared() < 1.0E-6f) {
            x.set(1, 0, 0);
        } else {
            x.normalize();
        }
        Vector3f z = new Vector3f(x).cross(y).normalize();
        Quaternionf rotation = new Matrix3f(x, y, z).getNormalizedRotation(new Quaternionf());
        Displays.transform(dagger, rotation, scale);
    }

    private void launch(ServerPlayer player, Volley volley) {
        Entity dagger = volley.pending.pollFirst();
        volley.idle = 0;
        if (dagger != null) {
            volley.slot.remove(dagger);
            fly(player, dagger);
        }
        if (volley.pending.isEmpty()) {
            volley.task.cancel();
            volleys.remove(player.getUUID());
            Abilities.used(player, "astra-daggers");
        }
    }

    private void fly(ServerPlayer player, Entity dagger) {
        ServerLevel level = Fx.level(player);
        Vec3 direction = player.getLookAngle().normalize();
        double speed = Config.getDouble("abilities.astra-daggers.speed", 1.1);
        double range = Config.getInt("abilities.astra-daggers.range", 30);
        double damage = Config.getDouble("abilities.damage.astra-daggers", 4.0);
        Vec3 step = direction.scale(speed);
        orient(dagger, direction.yRot((float) Math.PI));
        Fx.sound(player, "entity.arrow.shoot", 1.0, 1.6);
        Vec3[] at = {player.getEyePosition().add(direction.scale(1.2))};
        double[] travelled = {0};
        Scheduler.every(1, () -> {
            if (dagger.isRemoved()) {
                return false;
            }
            BlockPos pos = BlockPos.containing(at[0].x, at[0].y, at[0].z);
            boolean wall = !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
            if (travelled[0] >= range || wall) {
                impact(level, at[0], false);
                Displays.remove(dagger);
                daggerStreak.put(player.getUUID(), 0);
                return false;
            }
            at[0] = at[0].add(step);
            travelled[0] += speed;
            for (LivingEntity target : Fx.living(level, at[0], 0.6)) {
                if (target == player || Fx.trusted(player, target)) {
                    continue;
                }
                double piercing = Config.getDouble("abilities.astra-daggers.armor-piercing", 0.0);
                if (piercing > 0 && target instanceof ServerPlayer) {
                    Fx.damage(target, player, damage * (1 - piercing));
                    Fx.trueDamage(target, player, damage * piercing);
                } else {
                    Fx.damage(target, player, damage);
                }
                int glow = Config.getInt("abilities.astra-daggers.glowing-duration-ticks", 60);
                if (glow > 0) {
                    Fx.effect(target, MobEffects.GLOWING, glow, 0, false, false);
                }
                if (target instanceof ServerPlayer) {
                    daggerStreak.merge(player.getUUID(), 1, Integer::sum);
                    Progress.progress(player, Achievement.PIERCING_PRECISION,
                            Math.min(5, daggerStreak.get(player.getUUID())));
                }
                impact(level, target.position().add(0, 1, 0), true);
                Displays.remove(dagger);
                return false;
            }
            dagger.setPos(at[0].x, at[0].y, at[0].z);
            Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 0.9), at[0], 3, 0.05, 0.05, 0.05, 0);
            Fx.particles(level, "reverse_portal", at[0], 2, 0.03, 0.03, 0.03, 0.01);
            return true;
        });
    }

    private static void impact(ServerLevel level, Vec3 at, boolean hit) {
        Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 1.3), at, hit ? 60 : 20, 0.5, 0.5, 0.5, 0);
        Fx.particles(level, "reverse_portal", at, hit ? 40 : 15, 0.4, 0.4, 0.4, 0.02);
        if (hit) {
            Fx.particles(level, "enchanted_hit", at, 30, 0.5, 0.5, 0.5, 0);
            Fx.particles(level, "witch", at, 20, 0.4, 0.4, 0.4, 0);
        }
    }

    private void discard(UUID id) {
        Volley volley = volleys.remove(id);
        if (volley != null) {
            volley.pending.forEach(Displays::remove);
            volley.pending.clear();
            volley.task.cancel();
        }
    }

    // ---- Astral Projection ----

    private void projection(ServerPlayer player) {
        UUID id = player.getUUID();
        if (projections.containsKey(id)) {
            endProjection(player);
            return;
        }
        if (!Abilities.canUse(player, "astra-projection")) {
            return;
        }
        ServerLevel level = Fx.level(player);
        Vec3 origin = player.position();
        GameType mode = player.gameMode.getGameModeForPlayer();
        int seconds = Config.getInt("abilities.durations.astra-projection", 10);
        int duration = seconds * 20;
        double radius = Config.getDouble("abilities.astra-projection.radius", 128.0);
        Vec3 chest = origin.add(0, 1, 0);
        Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 1.0), chest, 60, 0.4, 1.0, 0.4, 0);
        Fx.particles(level, "reverse_portal", chest, 40, 0.4, 1.0, 0.4, 0);
        Fx.particles(level, "soul", chest, 20, 0.3, 0.5, 0.3, 0.02);
        Fx.soundTo(player, "entity.illusioner.mirror_move", 1.0, 1.5);
        Fx.soundTo(player, "entity.enderman.teleport", 1.0, 1.3);
        // Saved, so a crash cannot leave anyone stuck as a spectator.
        PlayerData.setExtra(player, "projection", level.dimension().identifier() + ";" + origin.x + ";" + origin.y
                + ";" + origin.z + ";" + mode.name());
        PlayerData.save();
        // Before the switch to spectator, so the copy gets the pose and equipment they had.
        Entity body = body(player, level, origin);
        player.setGameMode(GameType.SPECTATOR);
        int[] elapsed = {0};
        Scheduler.Task task = Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || !projections.containsKey(id)) {
                endProjection(player);
                return false;
            }
            elapsed[0]++;
            if (elapsed[0] % 4 == 0 && (player.level() != level || player.position().distanceTo(origin) > radius)) {
                Fx.teleport(player, level, origin);
                Fx.tell(player, "\u00a7d\u00a7oYou cannot travel that far from your body!");
            }
            if (elapsed[0] % 20 == 0) {
                Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 0.7), chest, 8, 0.3, 0.8, 0.3, 0);
                Fx.particles(level, "soul", origin.add(0, 1.2, 0), 3, 0.2, 0.3, 0.2, 0.01);
            }
            if (duration - elapsed[0] == 60) {
                Fx.tell(player, "\u00a7d\u00a7o3 seconds remaining...");
            }
            if (elapsed[0] >= duration) {
                endProjection(player);
                return false;
            }
            return true;
        });
        projections.put(id, new Projection(level, origin, player.getYRot(), player.getXRot(), mode, body, task));
        Abilities.usedFor(player, "astra-projection", seconds);
        Abilities.announce(player, "Astral Projection");
        Fx.tell(player, "\u00a7d\u00a7oYour soul leaves your body... (" + seconds + "s)");
    }

    /** A mannequin wearing the player's skin and equipment, standing where their soul left. */
    private static Entity body(ServerPlayer player, ServerLevel level, Vec3 origin) {
        if (!Config.getBoolean("abilities.astra-projection.body", true)) {
            return null;
        }
        Entity entity = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("mannequin"))
                .create(level, EntitySpawnReason.TRIGGERED);
        if (!(entity instanceof LivingEntity body)) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        tag.store("profile", ResolvableProfile.CODEC, ResolvableProfile.createResolved(player.getGameProfile()));
        tag.putBoolean("immovable", true);
        tag.putBoolean("hide_description", true);
        tag.putBoolean("Invulnerable", true);
        body.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        body.setPos(origin.x, origin.y, origin.z);
        body.setYRot(player.getYRot());
        body.setXRot(player.getXRot());
        body.setYHeadRot(player.getYRot());
        body.setYBodyRot(player.getYRot());
        body.setCustomName(Component.literal(player.getScoreboardName()));
        body.setCustomNameVisible(true);
        body.setNoGravity(true);
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            body.setItemSlot(slot, player.getItemBySlot(slot).copy());
        }
        Displays.track(body);
        level.addFreshEntity(body);
        return body;
    }

    private void endProjection(ServerPlayer player) {
        Projection projection = projections.remove(player.getUUID());
        if (projection == null) {
            return;
        }
        projection.task().cancel();
        Displays.remove(projection.body());
        Abilities.end(player, "astra-projection");
        if (player.hasDisconnected()) {
            return; // restored from the saved copy at the next join
        }
        PlayerData.setExtra(player, "projection", null);
        Fx.teleport(player, projection.level(), projection.origin(), projection.yaw(), projection.pitch());
        player.setGameMode(projection.mode());
        returned(player);
    }

    private static void returned(ServerPlayer player) {
        ServerLevel level = Fx.level(player);
        Vec3 chest = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 1.0), chest, 60, 0.4, 1.0, 0.4, 0);
        Fx.particles(level, "reverse_portal", chest, 40, 0.4, 1.0, 0.4, 0);
        Fx.particles(level, "soul", chest, 15, 0.3, 0.5, 0.3, 0.02);
        Fx.soundTo(player, "entity.illusioner.mirror_move", 1.0, 0.8);
        Fx.tell(player, "\u00a7d\u00a7oYour soul returns to your body.");
    }

    /** Puts back a projection that was cut short by a disconnect or crash. */
    void restore(ServerPlayer player) {
        String saved = PlayerData.extra(player, "projection");
        if (saved == null) {
            return;
        }
        PlayerData.setExtra(player, "projection", null);
        String[] parts = saved.split(";");
        for (ServerLevel level : Fx.level(player).getServer().getAllLevels()) {
            if (level.dimension().identifier().toString().equals(parts[0])) {
                Fx.teleport(player, level, new Vec3(Double.parseDouble(parts[1]),
                        Double.parseDouble(parts[2]), Double.parseDouble(parts[3])));
            }
        }
        player.setGameMode(GameType.valueOf(parts[4]));
        returned(player);
    }

    // ---- Dimensional Drift ----

    private void drift(ServerPlayer player) {
        if (!Abilities.canUse(player, "astra-drift")) {
            return;
        }
        double power = Config.getDouble("abilities.astra-drift.power", 2.8);
        double lift = Config.getDouble("abilities.astra-drift.lift", 0.35);
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() > 1.0E-6) {
            flat = flat.normalize();
        }
        Fx.velocity(player, new Vec3(flat.x * power, lift * power, flat.z * power));
        int invisible = Config.getInt("abilities.astra-drift.invisibility", 3);
        int immune = Config.getInt("abilities.astra-drift.fall-immunity", 6);
        Fx.effect(player, MobEffects.INVISIBILITY, invisible * 20, 0, false, false);
        fallImmuneUntil.put(player.getUUID(), System.currentTimeMillis() + immune * 1000L);
        ServerLevel level = Fx.level(player);
        Vec3 chest = player.position().add(0, 1, 0);
        Fx.particles(level, Fx.dust(Fx.ASTRA_PURPLE, 1.3), chest, 50, 0.5, 0.8, 0.5, 0);
        Fx.particles(level, "reverse_portal", chest, 45, 0.4, 0.6, 0.4, 0.05);
        Fx.particles(level, "witch", player.position(), 15, 0.4, 0.4, 0.4, 0);
        Fx.sound(player, "entity.illusioner.mirror_move", 1.0, 1.4);
        Fx.sound(player, "entity.enderman.teleport", 0.7, 1.6);
        int[] ticks = {0};
        Scheduler.every(1, () -> {
            if (ticks[0]++ >= 12 || player.hasDisconnected() || !player.isAlive()) {
                return false;
            }
            Vec3 at = player.position().add(0, 0.4, 0);
            Fx.particles(Fx.level(player), Fx.dust(Fx.ASTRA_PURPLE, 0.9), at, 4, 0.2, 0.2, 0.2, 0);
            Fx.particles(Fx.level(player), "end_rod", at, 2, 0.1, 0.1, 0.1, 0.01);
            return true;
        });
        Abilities.used(player, "astra-drift");
        Abilities.announce(player, "Dimensional Drift");
        Fx.tell(player, "\u00a7d\u00a7oYou blink through the dimensional rift!");
    }

    // ---- Dimensional Void ----

    private void dimensionalVoid(ServerPlayer player) {
        UUID id = player.getUUID();
        if (voids.containsKey(id)) {
            Fx.tell(player, "\u00a7c\u00a7oDimensional Void is already active!");
            return;
        }
        if (!Abilities.canUse(player, "astra-void")) {
            return;
        }
        double radius = Config.getDouble("abilities.astra-void.radius", 10.0);
        int seconds = Config.getInt("abilities.durations.astra-void", 8);
        int duration = seconds * 20;
        voids.put(id, player);
        dome(Fx.level(player), player.position(), radius);
        sphere(player, Math.min(radius, 2.8), 0);
        Fx.sound(player, "entity.warden.sonic_boom", 0.8, 1.5);
        Fx.sound(player, "block.beacon.deactivate", 1.0, 0.5);
        for (ServerPlayer target : Fx.enemyPlayers(player, radius)) {
            Fx.tell(target, "\u00a74\u00a7l\u00a7oYour gem abilities have been nullified!");
            Fx.soundTo(target, "block.beacon.deactivate", 1.0, 0.3);
        }
        int[] elapsed = {0};
        voidTasks.put(id, Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || elapsed[0] >= duration) {
                endVoid(player);
                return false;
            }
            elapsed[0]++;
            if (elapsed[0] % 20 == 0) {
                for (ServerPlayer target : Fx.enemyPlayers(player, radius)) {
                    Fx.effectLevel(target, MobEffects.MINING_FATIGUE, 30,
                            "abilities.astra-void.mining-fatigue-level", 2, false, true);
                    Fx.effectLevel(target, MobEffects.WEAKNESS, 30,
                            "abilities.astra-void.weakness-level", 1, false, true);
                }
            }
            if (elapsed[0] % 4 == 0) {
                sphere(player, Math.min(radius, 2.8), elapsed[0] * 0.12);
            }
            if (elapsed[0] % 10 == 0) {
                Fx.ring(Fx.level(player), Fx.dust(Fx.ASTRA_PURPLE, 1.0), player.position(), radius, 32, 0.3, 2);
            }
            if (elapsed[0] % 40 == 0) {
                Fx.sound(player, "block.beacon.ambient", 0.5, 0.3);
            }
            return true;
        }));
        Abilities.usedFor(player, "astra-void", seconds);
        Abilities.announce(player, "Dimensional Void");
        Fx.tell(player, "\u00a7d\u00a7oDimensional Void active for " + seconds + "s. Enemy abilities nullified in "
                + (int) radius + " block radius.");
    }

    private static void dome(ServerLevel level, Vec3 center, double radius) {
        for (int ring = 0; ring <= 8; ring++) {
            double theta = Math.PI / 2 * ring / 8;
            Fx.ring(level, Fx.dust(Fx.ASTRA_PURPLE, 1.2), center, radius * Math.cos(theta),
                    Math.max(8, (int) (radius * 4 * Math.cos(theta))), radius * Math.sin(theta), 1);
        }
    }

    private static void sphere(ServerPlayer player, double radius, double phase) {
        ServerLevel level = Fx.level(player);
        Vec3 mid = player.position().add(0, radius * 0.9, 0);
        for (int ring = 1; ring < 10; ring++) {
            double theta = Math.PI * ring / 10;
            double r = radius * Math.sin(theta);
            Fx.ring(level, Fx.dust(Fx.ASTRA_PURPLE, 1.1), mid, r, Math.max(10, (int) (r * 13)),
                    radius * Math.cos(theta), 1);
        }
        for (int swirl = 0; swirl < 3; swirl++) {
            double start = phase + swirl * Math.PI * 2 / 3;
            for (int i = 0; i < 64; i += 2) {
                double t = i / 63.0;
                double y = (t - 0.5) * 2 * radius * 0.95;
                double r = Math.sqrt(Math.max(0, radius * radius - y * y));
                double a = t * 4 * Math.PI + start;
                Fx.particles(level, "end_rod", mid.add(Math.cos(a) * r, y, Math.sin(a) * r), 1, 0, 0, 0, 0);
            }
        }
    }

    private void endVoid(ServerPlayer player) {
        if (voids.remove(player.getUUID()) == null) {
            return;
        }
        Scheduler.Task task = voidTasks.remove(player.getUUID());
        if (task != null) {
            task.cancel();
        }
        Abilities.end(player, "astra-void");
        if (!player.hasDisconnected()) {
            Fx.tell(player, "\u00a7d\u00a7oDimensional Void faded.");
            Fx.soundTo(player, "block.beacon.activate", 0.5, 1.5);
        }
    }

    /** True inside the void of someone who does not trust this player. */
    boolean suppresses(ServerPlayer target) {
        double radius = Config.getDouble("abilities.astra-void.radius", 10.0);
        for (ServerPlayer user : voids.values()) {
            if (user != target && user.level() == target.level() && user.distanceTo(target) <= radius
                    && !PlayerData.trusts(user, target)) {
                return true;
            }
        }
        return false;
    }

    // ---- passives: phasing and souls ----

    @Override
    boolean cancelsDamage(ServerPlayer victim, DamageSource source, float amount) {
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_FALL)) {
            Long until = fallImmuneUntil.get(victim.getUUID());
            return until != null && until > System.currentTimeMillis();
        }
        if (source.getEntity() == null || !active(victim)) {
            return false;
        }
        int tier = tier(victim);
        double chance = Config.getDouble("passives.astra.tier" + tier + ".phase-chance", tier == 1 ? 0.1 : 0.15);
        if (ThreadLocalRandom.current().nextDouble() >= chance) {
            return false;
        }
        Fx.tell(victim, "\u00a7d\u00a7oYou phased through the attack!");
        return true;
    }

    @Override
    void onKill(ServerPlayer killer, LivingEntity dead) {
        if (!active(killer)) {
            return;
        }
        boolean player = dead instanceof ServerPlayer;
        double bonus = player ? Config.getDouble("abilities.soul-absorption.player-kill-hearts", 10.0)
                : Config.getDouble("abilities.soul-absorption.mob-kill-hearts", 4.0);
        int seconds = Config.getInt("abilities.soul-absorption.duration", 60);
        AttributeInstance health = killer.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) {
            return;
        }
        Identifier key = Identifier.fromNamespaceAndPath("blissgems", "soul_absorb_" + ++soulModifiers);
        health.addTransientModifier(new AttributeModifier(key, bonus, AttributeModifier.Operation.ADD_VALUE));
        Scheduler.later(seconds * 20, () -> {
            if (!killer.hasDisconnected()) {
                health.removeModifier(key);
                if (killer.getHealth() > killer.getMaxHealth()) {
                    killer.setHealth(killer.getMaxHealth());
                }
            }
        });
        Fx.particles(killer, "soul", 1, 6, 0.5, 0.05);
        Fx.particles(killer, "enchanted_hit", 1, 4, 0.5, 0);
        Fx.soundTo(killer, "entity.experience_orb.pickup", 1.0, 1.5);
        Fx.soundTo(killer, "block.soul_sand.break", 1.0, 1.5);
        Fx.effect(killer, MobEffects.REGENERATION, seconds * 20, 0);
        String name = player ? ((ServerPlayer) dead).getScoreboardName()
                : BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).getPath().replace('_', ' ');
        Fx.tell(killer, "\u00a7d\u00a7oAbsorbed soul from " + name + "! +" + bonus / 2 + " hearts for "
                + seconds + "s");
    }

    private boolean tryCapture(ServerPlayer player, Entity entity) {
        if (!player.isShiftKeyDown() || player.isSpectator() || !(entity instanceof LivingEntity mob)
                || mob instanceof ServerPlayer || !active(player) || !mob.isAlive()) {
            return false;
        }
        Long last = lastCapture.get(player.getUUID());
        if (last != null && System.currentTimeMillis() - last < 1000) {
            return false;
        }
        List<Soul> held = souls.computeIfAbsent(player.getUUID(), id -> new ArrayList<>());
        if (held.size() >= maxSouls()) {
            Fx.tell(player, "\u00a7c\u00a7oYour gem is full! (Max " + maxSouls() + " souls)");
            return false;
        }
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        if (List.of("ender_dragon", "wither", "warden", "armor_stand", "villager", "wandering_trader",
                "mannequin")
                .contains(type)) {
            Fx.tell(player, "\u00a7c\u00a7oThis entity cannot be captured!");
            return false;
        }
        Soul soul = new Soul(type, mob.getCustomName());
        held.add(soul);
        ServerLevel level = Fx.level(mob);
        Vec3 at = mob.position().add(0, 1, 0);
        mob.discard();
        Fx.particles(level, "reverse_portal", at, 50, 0.5, 0.5, 0.5, 0.1);
        Fx.particles(level, "witch", at, 30, 0.5, 0.5, 0.5, 0);
        Fx.soundTo(player, "block.portal.travel", 0.15, 2.0);
        Fx.tell(player, "\u00a7d\u00a7lSoul Captured! \u00a7d\u00a7oCaptured " + name(soul) + " (" + held.size()
                + "/" + maxSouls() + ")");
        lastCapture.put(player.getUUID(), System.currentTimeMillis());
        return true;
    }

    private static String name(Soul soul) {
        return soul.name() != null ? soul.name().getString() : soul.type().replace('_', ' ');
    }

    /** /bliss release */
    void release(ServerPlayer player) {
        if (!has(player)) {
            Fx.tell(player, "\u00a7c\u00a7oOnly Astra gem holders can release captured souls!");
            return;
        }
        if (!Gems.passivesActive(player)) {
            Fx.tell(player, "\u00a7c\u00a7oYour gem energy is too low to release souls!");
            return;
        }
        List<Soul> held = souls.get(player.getUUID());
        if (held == null || held.isEmpty()) {
            Fx.tell(player, "\u00a7c\u00a7oNo souls captured!");
            return;
        }
        ServerLevel level = Fx.level(player);
        Vec3 look = player.getLookAngle();
        Vec3 at = new Vec3(player.getX() + look.x * 2, player.getY(), player.getZ() + look.z * 2);
        Collections.reverse(held);
        int released = 0;
        for (Soul soul : held) {
            Entity entity = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(soul.type()))
                    .create(level, EntitySpawnReason.TRIGGERED);
            if (entity == null) {
                continue;
            }
            entity.setPos(at.x, at.y, at.z);
            if (soul.name() != null) {
                entity.setCustomName(soul.name());
                entity.setCustomNameVisible(true);
            }
            level.addFreshEntity(entity);
            Fx.particles(level, "portal", at.add(0, 1, 0), 30, 0.5, 0.5, 0.5, 0.1);
            released++;
        }
        held.clear();
        Fx.soundTo(player, "block.portal.travel", 1.0, 0.8);
        Fx.tell(player, "\u00a7d\u00a7lReleased " + released + " captured soul(s)!");
    }

    /** /bliss souls */
    void listSouls(ServerPlayer player) {
        if (!has(player)) {
            Fx.tell(player, "\u00a7c\u00a7oOnly Astra gem holders can view captured souls!");
            return;
        }
        List<Soul> held = souls.getOrDefault(player.getUUID(), List.of());
        Fx.tell(player, "\u00a7d\u00a7lCaptured Souls \u00a77(" + held.size() + "/" + maxSouls() + ")");
        held.forEach(soul -> Fx.tell(player, "\u00a78- \u00a7f" + name(soul)));
    }

    @Override
    void leave(ServerPlayer player) {
        discard(player.getUUID());
        endProjection(player);
        endVoid(player);
        fallImmuneUntil.remove(player.getUUID());
    }

    @Override
    void stop(MinecraftServer server) {
        volleys.clear();
        projections.clear();
        voids.clear();
        voidTasks.clear();
        fallImmuneUntil.clear();
        souls.clear();
    }
}
