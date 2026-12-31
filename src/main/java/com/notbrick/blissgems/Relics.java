package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The non-gem items: Repair Kit pedestals, the Revive Beacon and the Prismatic Edge. */
final class Relics extends Gem {
    private static final int[] PRISM =
            {0x6A0BB8, 0xFF5555, 0x55FFFF, 0x55FF55, 0xFFFFFF, 0xFFFF55, 0xAA0000, 0xFFAA00};

    private record Beacon(ServerLevel level, Vec3 at, double range, long expiry) {
    }

    private final Set<BlockPos> pedestals = new HashSet<>();
    private final Map<UUID, Beacon> beacons = new HashMap<>();
    private final Map<UUID, Long> beamReady = new HashMap<>();
    private final Map<UUID, Integer> combo = new HashMap<>();
    private final Set<UUID> critting = new HashSet<>();

    Relics() {
        super("relics");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
    }

    void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item && GemItems.idOf(item.getItem()).equals("repair_kit")) {
                // Long enough for a tossed kit to land.
                Scheduler.later(40, () -> land(item, level));
            }
        });
    }

    // ---- repair kit ----

    private void land(ItemEntity item, ServerLevel level) {
        if (!item.isAlive() || !GemItems.idOf(item.getItem()).equals("repair_kit")) {
            return;
        }
        BlockPos beacon = item.blockPosition().below().immutable();
        if (!level.getBlockState(beacon).is(Blocks.BEACON) || pedestals.contains(beacon)) {
            return;
        }
        ServerPlayer owner = null;
        for (ServerPlayer near : Fx.players(level, item.position(), 8)) {
            if (owner == null || near.distanceTo(item) < owner.distanceTo(item)) {
                owner = near;
            }
        }
        if (Config.getBoolean("spawn-beacon.require-beacon-for-repairs", true)
                && (owner == null || !Rites.canRepair(owner, level, item.position()))) {
            return;
        }
        // One kit per pedestal, whatever the size of the stack.
        ItemStack rest = item.getItem().copy();
        rest.shrink(1);
        if (rest.isEmpty()) {
            item.discard();
        } else {
            item.setItem(rest);
        }
        pedestal(level, beacon);
    }

    private void pedestal(ServerLevel level, BlockPos pos) {
        pedestals.add(pos);
        Vec3 base = Vec3.atLowerCornerOf(pos);
        Vec3 top = base.add(0.5, 1, 0.5);
        int rate = Config.getInt("repair-kit.energy-per-second", 1);
        double radius = Config.getDouble("repair-kit.heal-radius", 10);
        int interval = Math.max(1, Config.getInt("repair-kit.update-interval", 20));
        String particle = Config.getString("repair-kit.particle", "HAPPY_VILLAGER").toLowerCase(Locale.ROOT);
        Fx.sound(level, base, "block.beacon.activate", 1, 1);
        Fx.particles(level, "end_rod", top, 50, 0.5, 1, 0.5, 0.1);
        for (ServerPlayer near : Fx.players(level, base, 15)) {
            Fx.tell(near, "\u00a7d\u00a7l\u2726 \u00a7d\u00a7oRepair Kit Pedestal activated!");
        }
        int[] energy = {Config.getInt("repair-kit.max-total-energy", 10)};
        int[] ticks = {0};
        Scheduler.every(1, () -> {
            boolean gone = !level.getBlockState(pos).is(Blocks.BEACON);
            ticks[0]++;
            if (!gone && ticks[0] % interval == 0) {
                int max = Config.getInt("energy.max-energy", 10);
                List<ServerPlayer> needy = new ArrayList<>(Fx.players(level, base, radius));
                needy.removeIf(player -> PlayerData.energy(player) >= max);
                if (needy.isEmpty()) {
                    gone = ticks[0] >= 1200;
                } else {
                    if (Config.getBoolean("repair-kit.prioritize-lowest", true)) {
                        needy.sort(Comparator.comparingInt(PlayerData::energy));
                    }
                    for (ServerPlayer player : needy) {
                        int amount = Math.min(Math.min(rate, max - PlayerData.energy(player)), energy[0]);
                        if (amount <= 0) {
                            break;
                        }
                        PlayerData.addEnergy(player, amount);
                        energy[0] -= amount;
                        Progress.progress(player, Achievement.GOOD_AS_NEW,
                                Progress.progress(player, Achievement.GOOD_AS_NEW) + amount);
                        Fx.particles(player, particle, 1.0, 10, 0.3, 0);
                        Fx.soundTo(player, "entity.experience_orb.pickup", 0.5, 1.5);
                        Fx.tell(player, "\u00a7a+" + amount + " energy from the Repair Kit");
                    }
                }
            }
            if (!gone && energy[0] > 0) {
                if (Config.getBoolean("repair-kit.play-effects", true)) {
                    Fx.particles(level, particle, top, Config.getInt("repair-kit.particle-count", 5),
                            0.3, 0.5, 0.3, 0);
                    if (ticks[0] % (interval * 3) == 0) {
                        Fx.ring(level, Fx.particle("end_rod"), base, radius, 16, 0.5, 1);
                    }
                }
                return true;
            }
            if (energy[0] <= 0) {
                for (ServerPlayer near : Fx.players(level, base, radius)) {
                    Fx.tell(near, "\u00a7d\u00a7oThe Repair Kit has been exhausted!");
                }
            }
            pedestals.remove(pos);
            Fx.sound(level, base, "block.beacon.deactivate", 1, 1);
            Fx.particles(level, "smoke", top, 30, 0.5, 1, 0.5, 0.05);
            return false;
        });
    }

    // ---- revive beacon ----

    void activateBeacon(ServerPlayer player, ItemStack stack) {
        int seconds = Config.getInt("revive-beacon.duration", 300);
        double range = Config.getDouble("revive-beacon.range", 10);
        ServerLevel level = Fx.level(player);
        Vec3 at = player.position();
        stack.shrink(1);
        Rituals.reviveBeacon(player, at);
        Fx.tell(player, "\u00a7e\u00a7lREVIVE BEACON RITUAL");
        Fx.tell(player, "\u00a77\u00a7oThe beacon of resurrection awakens... \u00a7f" + seconds + "s, "
                + (int) range + " blocks");
        UUID id = player.getUUID();
        Scheduler.later(60, () -> {
            Beacon beacon = new Beacon(level, at, range, level.getGameTime() + seconds * 20L);
            beacons.put(id, beacon);
            Fx.tell(player, "\u00a7a\u00a7l\u2726 Revive Beacon is now active!");
            Scheduler.every(20, () -> {
                if (beacons.get(id) != beacon) {
                    return false;
                }
                if (level.getGameTime() >= beacon.expiry()) {
                    beacons.remove(id);
                    Fx.tell(player, "\u00a7c\u00a7lYour Revive Beacon has expired!");
                    return false;
                }
                Fx.particles(level, "totem_of_undying", at.add(0, 1, 0), 10, 0.5, 0.5, 0.5, 0.05);
                return true;
            });
        });
    }

    /** If this player is dying inside their beacon, sets up the revival. The death itself goes ahead. */
    boolean revive(ServerPlayer player) {
        Beacon beacon = beacons.get(player.getUUID());
        if (beacon == null || beacon.level() != player.level() || beacon.level().getGameTime() >= beacon.expiry()
                || player.position().distanceTo(beacon.at()) > beacon.range()) {
            return false;
        }
        beacons.remove(player.getUUID());
        Gems.RITES.beforeRevival(player, beacon.level(), beacon.at());
        return true;
    }

    // ---- prismatic edge ----

    private static boolean edge(ServerPlayer player) {
        return GemItems.idOf(player.getMainHandItem()).equals("prismatic_edge");
    }

    static boolean holdingEdge(ServerPlayer player) {
        return edge(player);
    }

    /** Whole seconds until the beam can fire again, or 0. */
    int beamSeconds(ServerPlayer player) {
        long left = beamReady.getOrDefault(player.getUUID(), 0L) - Fx.level(player).getGameTime();
        return left > 0 ? (int) ((left + 19) / 20) : 0;
    }

    /** Sneak and left click. */
    void beam(ServerPlayer player) {
        if (!edge(player) || !player.isShiftKeyDown()) {
            return;
        }
        if (Gems.WEALTH.isLocked(player, player.getMainHandItem())) {
            return;
        }
        ServerLevel level = Fx.level(player);
        long now = level.getGameTime();
        long ready = beamReady.getOrDefault(player.getUUID(), 0L);
        if (ready > now) {
            Fx.tell(player, "\u00a7c\u00a7oPrismatic Beam is recharging - \u00a7f" + (ready - now + 19) / 20
                    + "s\u00a7c\u00a7o left.");
            return;
        }
        beamReady.put(player.getUUID(), now + Config.getInt("prismatic-edge.beam.cooldown-seconds", 120) * 20L);
        double range = Config.getDouble("prismatic-edge.beam.range", 24);
        double damage = Config.getDouble("prismatic-edge.beam.damage", 10);
        double radius = Config.getDouble("prismatic-edge.beam.hit-radius", 1.6);
        int freeze = Config.getInt("prismatic-edge.beam.freeze-seconds", 3);
        Vec3 eye = player.getEyePosition();
        Vec3 direction = player.getLookAngle().normalize();
        Set<LivingEntity> hit = new HashSet<>();
        Fx.sound(level, eye, "entity.ender_dragon.shoot", 1.2, 1.4);
        Fx.sound(level, eye, "block.beacon.activate", 1, 1.8);
        for (double travelled = 0; travelled < range; travelled += 0.4) {
            Vec3 point = eye.add(direction.scale(travelled));
            if (level.getBlockState(BlockPos.containing(point)).isSolid()) {
                break;
            }
            Fx.particles(level, Fx.dust(PRISM[(int) (travelled * 2) % PRISM.length], 1.4), point, 4,
                    0.08, 0.08, 0.08, 0);
            Fx.particles(level, "end_rod", point, 1, 0.03, 0.03, 0.03, 0);
            for (LivingEntity target : Fx.living(level, point, radius)) {
                if (target == player || !hit.add(target)) {
                    continue;
                }
                Fx.damage(target, player, damage);
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), freeze * 20 + 140));
                Fx.effect(target, MobEffects.SLOWNESS, freeze * 20, 6, true, true);
                Fx.effect(target, MobEffects.MINING_FATIGUE, freeze * 20, 2, true, true);
                Fx.sound(target, "block.glass.break", 1, 0.8);
                if (target instanceof ServerPlayer frozen) {
                    Stun.freeze(frozen, freeze);
                    Fx.tell(frozen, "\u00a7b\u00a7oYou are frozen solid!");
                }
            }
        }
        Fx.effect(player, MobEffects.REGENERATION, Config.getInt("prismatic-edge.beam.regen-seconds", 8) * 20,
                Math.max(0, Config.getInt("prismatic-edge.beam.regen-level", 2) - 1), true, true);
        Fx.tell(player, "\u00a7b\u00a7l\u2726 \u00a7fPrismatic Beam released!");
    }

    /** Five hits in a row, then every hit crits until you are struck. */
    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        if (source.getDirectEntity() != attacker || !edge(attacker)) {
            return amount;
        }
        UUID id = attacker.getUUID();
        if (critting.contains(id)) {
            Fx.particles(Fx.level(victim), "crit", victim.position().add(0, 1, 0), 25, 0.4, 0.4, 0.4, 0.4);
            Fx.sound(victim, "entity.player.attack.crit", 1, 1.2);
            return (float) (amount * Config.getDouble("prismatic-edge.combo.crit-multiplier", 1.5));
        }
        int hits = combo.merge(id, 1, Integer::sum);
        if (hits >= Config.getInt("prismatic-edge.combo.hits-required", 5)) {
            critting.add(id);
            combo.remove(id);
            Fx.soundTo(attacker, "item.trident.thunder", 1, 1.6);
            Fx.tell(attacker, "\u00a7b\u00a7l\u2726 \u00a7fCombo complete - \u00a7eyour hits now crit\u00a7f!");
        } else {
            Fx.soundTo(attacker, "block.note_block.chime", 0.7, 1.0 + hits * 0.15);
        }
        return amount;
    }

    @Override
    float incoming(ServerPlayer victim, DamageSource source, float amount) {
        combo.remove(victim.getUUID());
        if (critting.remove(victim.getUUID())) {
            Fx.tell(victim, "\u00a77\u00a7oYour crit streak was broken.");
        }
        return amount;
    }

    @Override
    void leave(ServerPlayer player) {
        combo.remove(player.getUUID());
        critting.remove(player.getUUID());
    }

    @Override
    void stop(net.minecraft.server.MinecraftServer server) {
        pedestals.clear();
        beacons.clear();
        beamReady.clear();
        combo.clear();
        critting.clear();
    }
}
