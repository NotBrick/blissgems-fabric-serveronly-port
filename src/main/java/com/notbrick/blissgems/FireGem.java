package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

final class FireGem extends Gem {
    private static final class Charge {
        int charge;
        Scheduler.Task task;
        Entity display;
    }

    private record Campfire(ServerLevel level, BlockPos pos, Scheduler.Task task) {
    }

    private static final class Crisp {
        final ServerLevel level;
        final Map<BlockPos, BlockState> scorched = new LinkedHashMap<>();
        final Map<BlockPos, BlockState> water = new LinkedHashMap<>();
        Scheduler.Task task;

        Crisp(ServerLevel level) {
            this.level = level;
        }
    }

    private static final String[] NETHER_BLOCKS =
            {"netherrack", "nether_bricks", "nether_brick_fence", "magma_block", "soul_sand"};
    private static final List<String> WATER_BLOCKS =
            List.of("water", "bubble_column", "kelp", "kelp_plant", "seagrass", "tall_seagrass");

    private final Map<UUID, Charge> charges = new HashMap<>();
    private final Map<UUID, Campfire> campfires = new HashMap<>();
    private final Map<UUID, Crisp> crisps = new HashMap<>();
    private final Map<UUID, Scheduler.Task> meteors = new HashMap<>();

    FireGem() {
        super("fire");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
        switch (slot) {
            case PRIMARY -> fireball(player);
            case SECONDARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    campfire(player);
                }
            }
            case TERTIARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    crisp(player);
                }
            }
            case QUATERNARY -> {
                if (Abilities.requireTier2(player, tier)) {
                    meteorShower(player);
                }
            }
            default -> { }
        }
    }

    // ---- Charged Fireball ----

    @Override
    boolean charging(ServerPlayer player) {
        return charges.containsKey(player.getUUID());
    }

    private void fireball(ServerPlayer player) {
        UUID id = player.getUUID();
        if (charges.containsKey(id)) {
            fire(player);
            return;
        }
        if (!Abilities.canUse(player, "fire-fireball")) {
            return;
        }
        Charge state = new Charge();
        charges.put(id, state);
        Fx.soundTo(player, "block.fire.ambient", 1.0, 0.5);
        Fx.tell(player, "\u00a76\u00a7oCharging fireball... Right-click again to fire!");
        ServerLevel level = Fx.level(player);
        ItemStack item = new ItemStack(
                BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("fire_charge")));
        state.display = Displays.spawn(level, player.position().add(0, 2.5, 0), item, 0.3f);
        burst(player);
        int[] elapsed = {0};
        boolean[] decaying = {false};
        state.task = Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || charges.get(id) != state) {
                cancelCharge(id);
                return false;
            }
            elapsed[0]++;
            int duration = Math.max(1, Config.getInt("abilities.fire-fireball.charge-duration-ticks", 300));
            int next;
            if (!decaying[0]) {
                next = Math.min(elapsed[0] * 100 / duration, 100);
                if (next >= 100) {
                    decaying[0] = true;
                }
            } else {
                String below = Fx.blockName(Fx.level(player), player.blockPosition().below());
                next = below.equals("obsidian") || below.equals("crying_obsidian")
                        ? state.charge : state.charge - 1;
                if (next <= 0) {
                    Fx.tell(player, "\u00a7c\u00a7oFireball charge fizzled!");
                    Fx.soundTo(player, "block.fire.extinguish", 1.0, 1.0);
                    cancelCharge(id);
                    return false;
                }
            }
            boolean reachedFull = next >= 100 && state.charge < 100;
            boolean milestone = next != state.charge && (next == 25 || next == 50 || next == 75);
            state.charge = next;
            if (state.display != null) {
                Displays.transform(state.display, new org.joml.Quaternionf(), 0.3f + next / 100.0f * 0.7f);
                state.display.setPos(player.getX(), player.getY() + 2.5, player.getZ());
            }
            chargeBar(player, next);
            if (milestone) {
                Fx.soundTo(player, "block.fire.ambient", 0.5, 1.0 + next / 100.0);
            }
            if (reachedFull) {
                Fx.soundTo(player, "entity.blaze.ambient", 1.0, 1.5);
                Fx.tell(player, "\u00a76\u00a7lFully charged! \u00a7eRight-click to fire!");
            }
            return true;
        });
    }

    private static void burst(ServerPlayer player) {
        ServerLevel level = Fx.level(player);
        Vec3 at = player.position();
        Fx.ring(level, Fx.particle("flame"), at, 1.4, 24, 0.2, 2);
        Fx.ring(level, Fx.dust(Fx.FIRE_ORANGE, 1.5), at, 1.4, 24, 0.4, 1);
        Fx.particles(level, "flame", at.add(0, 0.6, 0), 25, 0.4, 0.4, 0.4, 0.06);
        Fx.particles(level, "lava", at.add(0, 0.3, 0), 6, 0.5, 0.1, 0.5, 0);
    }

    private static void chargeBar(ServerPlayer player, int charge) {
        StringBuilder bar = new StringBuilder("\u00a76Fireball: \u00a7c");
        for (int i = 0; i < 20; i++) {
            bar.append(i < charge / 5 ? "\u2588" : "\u00a78\u2588");
        }
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(
                Text.legacy(bar.append(" \u00a7e").append(charge).append('%').toString(), null)));
    }

    private void fire(ServerPlayer player) {
        Charge state = charges.get(player.getUUID());
        int charge = state.charge;
        cancelCharge(player.getUUID());
        if (charge < Config.getInt("abilities.fire-fireball.min-charge", 10)) {
            Fx.tell(player, "\u00a7c\u00a7oNot enough charge!");
            return;
        }
        double power = Config.getDouble("abilities.fire-fireball.yield-base", 1.5)
                + Config.getDouble("abilities.fire-fireball.yield-per-percent", 0.025) * charge;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        ServerLevel level = Fx.level(player);
        LargeFireball ball = new LargeFireball(level, player, look, Math.max(1, (int) Math.round(power)));
        Vec3 start = eye.add(look.scale(1.5));
        ball.setPos(start.x, start.y, start.z);
        ball.setDeltaMovement(look.scale(Config.getDouble("abilities.fire-fireball.speed", 1.5) + charge / 100.0));
        ball.addTag("blissgems_fireball");
        level.addFreshEntity(ball);
        Fx.sound(player, "entity.blaze.shoot", 1.0, 0.5 + charge / 200.0);
        Fx.particles(level, "flame", eye, 20 + charge / 2, 0.5, 0.5, 0.5, 0.1);
        Abilities.used(player, "fire-fireball");
        Fx.tell(player, "\u00a76\u00a7oFired at " + charge + "% power!");
    }

    private void cancelCharge(UUID id) {
        Charge state = charges.remove(id);
        if (state != null) {
            state.task.cancel();
            Displays.remove(state.display);
        }
    }

    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        Entity direct = source.getDirectEntity();
        return direct != null && direct.entityTags().contains("blissgems_fireball")
                ? (float) (amount * Config.getDouble("abilities.fire-fireball.damage-multiplier", 1.0)) : amount;
    }

    /** Your own fireball never hurts you. */
    @Override
    boolean cancelsDamage(ServerPlayer victim, DamageSource source, float amount) {
        return source.getDirectEntity() instanceof LargeFireball ball && ball.getOwner() == victim;
    }

    // ---- Cozy Campfire ----

    private void campfire(ServerPlayer player) {
        if (!Abilities.canUse(player, "fire-campfire")) {
            return;
        }
        UUID id = player.getUUID();
        removeCampfire(id);
        ServerLevel level = Fx.level(player);
        double range = Config.getDouble("abilities.fire-campfire.range", 15.0);
        BlockHitResult hit = Fx.lookingAtBlock(player, range);
        BlockPos pos;
        if (hit != null) {
            pos = hit.getBlockPos().relative(hit.getDirection());
        } else {
            Vec3 far = player.getEyePosition().add(player.getLookAngle().scale(range));
            pos = Fx.surface(level, far.x, far.z).above();
        }
        if (!level.getBlockState(pos).canBeReplaced()) {
            pos = pos.above();
            if (!level.getBlockState(pos).canBeReplaced()) {
                Fx.tell(player, "\u00a7c\u00a7oCannot place campfire here!");
                return;
            }
        }
        BlockPos at = pos;
        Fx.setBlock(level, at, "campfire");
        Vec3 corner = new Vec3(at.getX(), at.getY(), at.getZ());
        Vec3 middle = corner.add(0.5, 0, 0.5);
        double radius = Config.getDouble("abilities.fire-campfire.radius", 5.0);
        double damage = Config.getDouble("abilities.damage.fire-campfire", 2.0);
        int burn = Config.getInt("abilities.fire-campfire.burn-duration", 3);
        int seconds = Config.getInt("abilities.durations.fire-campfire", 60);
        int duration = seconds * 20;
        Fx.sound(level, middle, "block.campfire.crackle", 1.0, 1.0);
        Fx.tell(player, "\u00a76\u00a7oPlaced Campfire! Heals you and burns enemies for 1 minute.");
        int[] elapsed = {0};
        Scheduler.Task task = Scheduler.every(1, () -> {
            if (!Fx.blockName(level, at).equals("campfire")) {
                campfires.remove(id);
                Fx.tell(player, "\u00a76\u00a7oCampfire was destroyed!");
                return false;
            }
            if (elapsed[0] >= duration) {
                campfires.remove(id);
                removeCampfireBlock(level, at);
                Fx.tell(player, "\u00a76\u00a7oCampfire expired!");
                return false;
            }
            if (elapsed[0] % 20 == 0) {
                for (LivingEntity target : Fx.living(level, middle, radius)) {
                    if (target == player || Fx.trusted(player, target)) {
                        if (target instanceof ServerPlayer) {
                            Fx.effectLevel(target, MobEffects.REGENERATION, 40,
                                    "abilities.fire-campfire.regen-level", 4, false, true);
                        }
                        continue;
                    }
                    Fx.damage(target, player, damage);
                    target.setRemainingFireTicks(burn * 20);
                    Fx.particles(target, "flame", 1, 10, 0.3, 0.02);
                }
                Fx.sound(level, middle, "block.campfire.crackle", 0.5, 1.0);
            }
            if (elapsed[0] % 5 == 0) {
                Fx.ring(level, Fx.dust(Fx.FIRE_ORANGE, 1.0), middle, radius, 48, 0.3, 3);
                Fx.ring(level, Fx.particle("flame"), middle, radius, 48, 0.8, 1);
                Fx.ring(level, Fx.particle("lava"), middle, radius, 12, 1.2, 1);
                Fx.particles(level, "flame", middle.add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.02);
                Fx.particles(level, "lava", middle.add(0, 0.5, 0), 8, 0.5, 0.2, 0.5, 0);
            }
            elapsed[0]++;
            return true;
        });
        campfires.put(id, new Campfire(level, at, task));
        Abilities.usedFor(player, "fire-campfire", seconds);
    }

    private static void removeCampfireBlock(ServerLevel level, BlockPos pos) {
        if (Fx.blockName(level, pos).equals("campfire")) {
            Fx.setBlock(level, pos, "air");
            Fx.sound(level, Vec3.atCenterOf(pos), "block.fire.extinguish", 1.0, 1.0);
        }
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 2, 2))) {
            if (Fx.blockName(level, near).equals("fire")) {
                Fx.setBlock(level, near.immutable(), "air");
            }
        }
    }

    private void removeCampfire(UUID id) {
        Campfire old = campfires.remove(id);
        if (old != null) {
            old.task().cancel();
            removeCampfireBlock(old.level(), old.pos());
        }
    }

    // ---- Crisp ----

    private void crisp(ServerPlayer player) {
        UUID id = player.getUUID();
        if (crisps.containsKey(id)) {
            Fx.tell(player, "\u00a7c\u00a7oCrisp is already active!");
            return;
        }
        if (!Abilities.canUse(player, "fire-crisp")) {
            return;
        }
        ServerLevel level = Fx.level(player);
        BlockPos center = player.blockPosition();
        Vec3 at = player.position();
        int radius = Config.getInt("abilities.fire-crisp.radius", 10);
        int seconds = Config.getInt("abilities.durations.fire-crisp", 15);
        int duration = seconds * 20;
        Crisp state = new Crisp(level);
        crisps.put(id, state);
        Fx.soundTo(player, "block.lava.ambient", 1.5, 0.5);
        Fx.soundTo(player, "entity.blaze.ambient", 1.0, 0.7);
        Fx.tell(player, "\u00a76\u00a7lCrisp! \u00a7eEvaporating water and scorching the earth for " + seconds + "s!");
        evaporate(state, center, radius);
        scorch(state, center, radius);
        for (double r = 1; r <= radius; r += 1.5) {
            Fx.ring(level, Fx.particle("flame"), at, r, 36, 0.3, 1);
        }
        Fx.ring(level, Fx.dust(Fx.FIRE_ORANGE, 1.5), at, radius, 48, 0.5, 5);
        int[] elapsed = {0};
        state.task = Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || elapsed[0] >= duration) {
                endCrisp(player);
                return false;
            }
            elapsed[0]++;
            if (elapsed[0] % 10 == 0 && Fx.level(player) == level) {
                evaporate(state, player.blockPosition(), radius);
            }
            if (elapsed[0] % 20 == 0) {
                ThreadLocalRandom random = ThreadLocalRandom.current();
                for (int i = 0; i < 8; i++) {
                    double angle = random.nextDouble() * Math.PI * 2;
                    double r = random.nextDouble() * radius;
                    Vec3 spot = player.position().add(Math.cos(angle) * r, 0.2, Math.sin(angle) * r);
                    Fx.particles(Fx.level(player), "lava", spot, 1, 0.1, 0.1, 0.1, 0);
                    Fx.particles(Fx.level(player), "flame", spot, 1, 0.1, 0.1, 0.1, 0.01);
                }
                Fx.sound(player, "block.fire.ambient", 0.4, 0.8);
            }
            return true;
        });
        Abilities.usedFor(player, "fire-crisp", seconds);
    }

    private static void scorch(Crisp state, BlockPos center, int radius) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z > radius * radius) {
                    continue;
                }
                BlockPos surface = Fx.surface(state.level, center.getX() + x, center.getZ() + z);
                BlockState block = state.level.getBlockState(surface);
                String name = Fx.blockName(state.level, surface);
                if (state.level.getBlockEntity(surface) != null || block.isAir()
                        || block.getCollisionShape(state.level, surface).isEmpty() || name.startsWith("nether")
                        || name.equals("magma_block") || name.equals("soul_sand") || name.equals("bedrock")
                        || name.contains("portal")) {
                    continue;
                }
                state.scorched.put(surface, block);
                Fx.setBlock(state.level, surface, NETHER_BLOCKS[random.nextInt(NETHER_BLOCKS.length)]);
            }
        }
    }

    private static void evaporate(Crisp state, BlockPos center, int radius) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            if (pos.distSqr(center) > radius * radius) {
                continue;
            }
            BlockState block = state.level.getBlockState(pos);
            if (block.isAir() || !WATER_BLOCKS.contains(Fx.blockName(state.level, pos))) {
                continue;
            }
            BlockPos fixed = pos.immutable();
            state.water.putIfAbsent(fixed, block);
            Fx.particles(state.level, "cloud", Vec3.atCenterOf(fixed), 3, 0.2, 0.2, 0.2, 0.02);
            Fx.setBlock(state.level, fixed, "air");
        }
    }

    private static void restore(Crisp state) {
        state.scorched.forEach((pos, original) -> {
            String name = Fx.blockName(state.level, pos);
            if (name.startsWith("nether") || name.equals("magma_block") || name.equals("soul_sand")) {
                state.level.setBlockAndUpdate(pos, original);
            }
        });
        state.water.forEach((pos, original) -> {
            if (state.level.getBlockState(pos).isAir()) {
                state.level.setBlockAndUpdate(pos, original);
            }
        });
    }

    private void endCrisp(ServerPlayer player) {
        Crisp state = crisps.remove(player.getUUID());
        if (state == null) {
            return;
        }
        state.task.cancel();
        restore(state);
        Abilities.end(player, "fire-crisp");
        if (!player.hasDisconnected()) {
            Fx.tell(player, "\u00a76\u00a7oCrisp faded. Terrain restored.");
        }
    }

    /** Scorched blocks cannot be mined, or restoring them would duplicate items. */
    boolean isScorched(Level level, BlockPos pos) {
        return crisps.values().stream().anyMatch(crisp -> crisp.level == level && crisp.scorched.containsKey(pos));
    }

    // ---- Meteor Shower ----

    private void meteorShower(ServerPlayer player) {
        if (!Abilities.canUse(player, "fire-meteor-shower")) {
            return;
        }
        UUID id = player.getUUID();
        ServerLevel level = Fx.level(player);
        BlockHitResult hit = Fx.lookingAtBlock(player, Config.getDouble("abilities.fire-meteor-shower.range", 50));
        BlockPos block;
        if (hit != null) {
            block = hit.getBlockPos();
        } else {
            Vec3 far = player.getEyePosition().add(player.getLookAngle().scale(20));
            block = Fx.surface(level, far.x, far.z);
        }
        Vec3 target = new Vec3(block.getX() + 0.5, block.getY() + 1, block.getZ() + 0.5);
        int seconds = Config.getInt("abilities.durations.fire-meteor-shower", 8);
        int duration = seconds * 20;
        double radius = Config.getDouble("abilities.fire-meteor-shower.radius", 8.0);
        double damage = Config.getDouble("abilities.damage.fire-meteor-shower", 5.0);
        int interval = Math.max(1, Config.getInt("abilities.fire-meteor-shower.interval-ticks", 10));
        Fx.sound(player, "entity.blaze.shoot", 1.0, 0.3);
        Fx.tell(player, "\u00a76\u00a7lMeteor Shower! \u00a7eFire rains down for " + seconds + "s!");
        Fx.ring(level, Fx.dust(Fx.FIRE_ORANGE, 1.2), target, radius, 48, 0.5, 3);
        int[] elapsed = {0};
        meteors.put(id, Scheduler.every(1, () -> {
            if (player.hasDisconnected() || !player.isAlive() || elapsed[0] >= duration) {
                meteors.remove(id);
                if (!player.hasDisconnected()) {
                    Fx.tell(player, "\u00a76\u00a7oMeteor Shower ended.");
                }
                return false;
            }
            elapsed[0]++;
            if (elapsed[0] % interval == 0) {
                meteor(player, level, target, radius, damage);
            }
            if (elapsed[0] % 20 == 0) {
                Fx.ring(level, Fx.dust(Fx.FIRE_ORANGE, 0.8), target, radius, 24, 0.3, 20);
            }
            return true;
        }));
        Abilities.usedFor(player, "fire-meteor-shower", seconds);
    }

    private static void meteor(ServerPlayer player, ServerLevel level, Vec3 target, double radius, double damage) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble() * Math.PI * 2;
        double r = Math.sqrt(random.nextDouble()) * radius;
        double x = target.x + Math.cos(angle) * r;
        double z = target.z + Math.sin(angle) * r;
        Vec3 sky = new Vec3(x, target.y + 20 + random.nextInt(10), z);
        Vec3 impact = new Vec3(x, Fx.surface(level, x, z).getY() + 0.5, z);
        Vec3 path = impact.subtract(sky).normalize();
        for (double d = 0; d < sky.distanceTo(impact); d += 0.8) {
            Vec3 trail = sky.add(path.scale(d));
            Fx.particles(level, "flame", trail, 30, 0.3, 0.3, 0.3, 0.03);
            Fx.particles(level, "lava", trail, 10, 0.15, 0.15, 0.15, 0);
        }
        Fx.particles(level, "flame", impact, 400, 3.0, 1.5, 3.0, 0.1);
        Fx.particles(level, "lava", impact, 150, 1.5, 0.6, 1.5, 0);
        Fx.particles(level, "explosion", impact, 30, 0.9, 0.3, 0.9, 0);
        Fx.particles(level, "soul_fire_flame", impact, 100, 1.5, 0.9, 1.5, 0.05);
        Fx.sound(level, impact, "entity.generic.explode", 0.6, 1.5);
        Fx.sound(level, impact, "block.lava.pop", 1.0, 0.8);
        for (LivingEntity living : Fx.enemies(player, impact, Config.getDouble("abilities.fire-meteor-shower.hit-radius", 2.5))) {
            if (living.level() != level) {
                continue;
            }
            Fx.damage(living, player, damage);
            living.setRemainingFireTicks(Config.getInt("abilities.fire-meteor-shower.fire-seconds", 3) * 20);
            Fx.particles(living, "flame", 1, 150, 1.2, 0.05);
        }
        float power = (float) Config.getDouble("abilities.fire-meteor-shower.yield", 2.0);
        if (power > 0) {
            level.explode(player, impact.x, impact.y, impact.z, power, true,
                    Config.getBoolean("abilities.fire-meteor-shower.break-blocks", true)
                            ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
        }
        BlockPos pos = BlockPos.containing(impact.x, impact.y, impact.z);
        if (level.getBlockState(pos).isAir() && !level.getBlockState(pos.below()).isAir()) {
            Fx.setBlock(level, pos, "fire");
        }
    }

    // ---- passives ----

    @Override
    void passive(ServerPlayer player, int tier) {
        if (Config.getBoolean("passives.fire.tier" + tier + ".fire-resistance", true)) {
            Fx.effect(player, MobEffects.FIRE_RESISTANCE,
                    Gems.passiveInterval() + 10, 0, true, false);
        }
    }

    @Override
    void leave(ServerPlayer player) {
        UUID id = player.getUUID();
        cancelCharge(id);
        removeCampfire(id);
        endCrisp(player);
        Scheduler.Task meteor = meteors.remove(id);
        if (meteor != null) {
            meteor.cancel();
        }
    }

    @Override
    void stop(MinecraftServer server) {
        campfires.keySet().stream().toList().forEach(this::removeCampfire);
        crisps.values().forEach(FireGem::restore);
        crisps.clear();
        charges.clear();
        meteors.clear();
    }
}
