package com.notbrick.blissgems;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

/** Reviving, the Spawn Beacon, the Restoration Book and the Tempered Mace. */
final class Rites extends Gem {
    private record Saved(Map<Integer, ItemStack> items, int level, float progress, int total,
                         ServerLevel world, Vec3 at) {
    }

    private final Map<UUID, Saved> reviving = new HashMap<>();
    private final Map<UUID, Long> restoring = new HashMap<>();
    private final Map<UUID, String> pending = new HashMap<>();
    private final Map<UUID, Long> maceReady = new HashMap<>();
    private long beaconTossed;
    private UUID beaconTosser;

    Rites() {
        super("rites");
    }

    @Override
    void use(ServerPlayer player, int tier, Abilities.Slot slot) {
    }

    void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item) {
                String id = GemItems.idOf(item.getItem());
                boolean head = item.getItem().has(DataComponents.PROFILE);
                if (id.equals("revive_beacon") || head) {
                    Scheduler.later(10, () -> offered(item, level, head));
                }
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> giveBack(handler.getPlayer()));
    }

    // ---- revive beacon: die, keep everything, respawn at the beacon ----

    /** Called as a player is about to die inside their beacon. */
    void beforeRevival(ServerPlayer player, ServerLevel world, Vec3 at) {
        Enchants.stripAll(player);
        Events.leave(player);
        Items.loseUpgraderCharges(player);
        player.closeContainer();
        Map<Integer, ItemStack> items = new HashMap<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                items.put(i, stack.copy());
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
        reviving.put(player.getUUID(), new Saved(items, player.experienceLevel, player.experienceProgress,
                player.totalExperience, world, at));
        player.experienceLevel = 0;
        player.experienceProgress = 0;
        player.totalExperience = 0;
        // The death screen is skipped, as the plugin does, on the next tick.
        Scheduler.later(1, () -> {
            if (!player.hasDisconnected() && !player.isAlive()) {
                player.connection.handleClientCommand(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            }
        });
    }

    boolean isReviving(ServerPlayer player) {
        return reviving.containsKey(player.getUUID());
    }

    private static void restoreItems(ServerPlayer player, Saved saved) {
        saved.items().forEach((slot, stack) -> player.getInventory().setItem(slot, stack));
        player.experienceLevel = saved.level();
        player.experienceProgress = saved.progress();
        player.totalExperience = saved.total();
    }

    /** Leaving before respawning must not lose anything. */
    private void giveBack(ServerPlayer player) {
        Saved saved = reviving.remove(player.getUUID());
        if (saved != null) {
            restoreItems(player, saved);
        }
    }

    void respawned(ServerPlayer player) {
        Saved saved = reviving.remove(player.getUUID());
        if (saved == null) {
            return;
        }
        restoreItems(player, saved);
        pardon(Fx.level(player).getServer(), player.getScoreboardName());
        if (PlayerData.energy(player) <= 0) {
            int energy = Config.getInt("revive-beacon.restore-energy", 3);
            PlayerData.setEnergy(player, energy);
            Fx.tell(player, "\u00a7b\u00a7l\u2726 Your energy has been restored to " + energy + "!");
        }
        Fx.teleport(player, saved.world(), saved.at());
        player.setHealth((float) Math.min(player.getMaxHealth(),
                Config.getDouble("revive-beacon.revive-health", player.getMaxHealth() / 2.0)));
        player.getFoodData().setFoodLevel(20);
        player.clearFire();
        Fx.effect(player, MobEffects.REGENERATION, 100, 1);
        Fx.effect(player, MobEffects.ABSORPTION, 200, 1);
        Fx.effect(player, MobEffects.FIRE_RESISTANCE, 200, 0);
        Fx.effect(player, MobEffects.GLOWING, 100, 0);
        Fx.particles(player, "totem_of_undying", 1.0, 100, 1.0, 0.2);
        Fx.sound(player, "item.totem.use", 1, 1);
        Fx.sound(player, "block.beacon.activate", 1, 1.5);
        Fx.tell(player, "\u00a7a\u00a7l\u2726 \u00a7f\u00a7lYOU HAVE BEEN REVIVED!");
        Fx.tell(player, "\u00a77Your Revive Beacon has saved you from death!");
    }

    private static void pardon(MinecraftServer server, String name) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "pardon " + name);
    }

    // ---- spawn beacon ----

    private static Vec3 spawnBeacon() {
        return new Vec3(Config.getDouble("spawn-beacon.x", 0.5), Config.getDouble("spawn-beacon.y", 64),
                Config.getDouble("spawn-beacon.z", 0.5));
    }

    private static boolean atSpawnBeacon(ServerLevel level, Vec3 at) {
        return level == level.getServer().overworld()
                && at.distanceTo(spawnBeacon()) <= Config.getDouble("spawn-beacon.radius", 15);
    }

    /** Minutes until the next repair window, or 0 while one is open. */
    private static int repairWait() {
        List<String> hours = Config.getList("spawn-beacon.repair-schedule.open-hours-utc");
        if (hours.isEmpty()) {
            hours = List.of("0", "6", "12", "18");
        }
        ZonedDateTime time = ZonedDateTime.now(ZoneOffset.UTC);
        int now = time.getHour() * 60 + time.getMinute();
        int length = Config.getInt("spawn-beacon.repair-schedule.duration-minutes", 60);
        int wait = Integer.MAX_VALUE;
        for (String hour : hours) {
            int start = Integer.parseInt(hour.trim()) * 60;
            if (Math.floorMod(now - start, 24 * 60) < length) {
                return 0;
            }
            wait = Math.min(wait, Math.floorMod(start - now, 24 * 60));
        }
        return wait;
    }

    static String repairStatus() {
        int wait = repairWait();
        return wait == 0 ? "\u00a7aOPEN" : "\u00a7cCLOSED \u00a77(opens in " + wait / 60 + "h " + wait % 60 + "m)";
    }

    /** Repairs are limited to the Spawn Beacon during its UTC windows. */
    static boolean canRepair(ServerPlayer player, ServerLevel level, Vec3 at) {
        if (!Config.getBoolean("spawn-beacon.require-beacon-for-repairs", true)) {
            return true;
        }
        if (!atSpawnBeacon(level, at)) {
            Vec3 beacon = spawnBeacon();
            Fx.tell(player, "\u00a7c\u00a7l[SPAWN BEACON] \u00a7cGem repairs can only be conducted at the Spawn "
                    + "Beacon! \u00a77(X: " + (int) beacon.x + ", Y: " + (int) beacon.y + ", Z: " + (int) beacon.z + ")");
            return false;
        }
        int wait = repairWait();
        if (wait == 0) {
            return true;
        }
        Fx.tell(player, "\u00a7c\u00a7l[SPAWN BEACON] \u00a7cThe repair matrix is \u00a7lCLOSED\u00a7c! \u00a77Opens in "
                + wait / 60 + "h " + wait % 60 + "m.");
        return false;
    }

    /** A Revive Beacon tossed at spawn, then within 30 seconds the head of the player to bring back. */
    private void offered(ItemEntity item, ServerLevel level, boolean head) {
        if (!item.isAlive() || !atSpawnBeacon(level, item.position())) {
            return;
        }
        ServerPlayer tosser = null;
        for (ServerPlayer near : Fx.players(level, item.position(), 8)) {
            if (tosser == null || near.distanceTo(item) < tosser.distanceTo(item)) {
                tosser = near;
            }
        }
        if (tosser == null) {
            return;
        }
        ItemStack stack = item.getItem();
        if (!head) {
            beaconTossed = System.currentTimeMillis();
            beaconTosser = tosser.getUUID();
            consume(item);
            Fx.sound(level, spawnBeacon(), "block.beacon.power_select", 1.5, 1.2);
            Fx.tell(tosser, "\u00a7e\u00a7l\u2726 [SPAWN BEACON] \u00a76Revive Beacon absorbed! Toss the victim's "
                    + "\u00a7fPlayer Head \u00a76at the beacon within 30 seconds!");
            return;
        }
        if (System.currentTimeMillis() - beaconTossed > 30000 || beaconTosser == null) {
            return;
        }
        ResolvableProfile profile = stack.get(DataComponents.PROFILE);
        String name = profile.partialProfile().name();
        UUID id = profile.partialProfile().id();
        if (name == null || name.isEmpty() || id == null) {
            Fx.tell(tosser, "\u00a7cThis player head is unidentifiable.");
            return;
        }
        consume(item);
        beaconTossed = 0;
        resurrect(level.getServer(), tosser, id, name);
    }

    private static void consume(ItemEntity item) {
        ItemStack rest = item.getItem().copy();
        rest.shrink(1);
        if (rest.isEmpty()) {
            item.discard();
        } else {
            item.setItem(rest);
        }
    }

    private static void resurrect(MinecraftServer server, ServerPlayer summoner, UUID id, String name) {
        pardon(server, name);
        int energy = Config.getInt("revive-beacon.restore-energy", 3);
        ServerPlayer victim = server.getPlayerList().getPlayer(id);
        if (victim == null) {
            PlayerData.setOfflineEnergy(id, energy);
        } else {
            PlayerData.setEnergy(victim, energy);
            Fx.teleport(victim, server.overworld(), spawnBeacon().add(0, 1, 0));
            victim.setHealth(victim.getMaxHealth());
            victim.getFoodData().setFoodLevel(20);
            Fx.effect(victim, MobEffects.REGENERATION, 100, 1);
            Fx.effect(victim, MobEffects.ABSORPTION, 200, 1);
            Fx.effect(victim, MobEffects.FIRE_RESISTANCE, 200, 0);
            Fx.sound(victim, "item.totem.use", 1, 1);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Fx.tell(player, "\u00a7d\u00a7l\u2726 [RESURRECTION] \u00a7e" + name + " \u00a77has been resurrected at the "
                    + "\u00a7bSpawn Beacon \u00a77by \u00a7e" + summoner.getScoreboardName() + "\u00a77!");
            Fx.soundTo(player, "ui.toast.challenge_complete", 0.8, 1.2);
        }
    }

    // ---- restoration book ----

    void restoration(ServerPlayer player, ItemStack book) {
        UUID id = player.getUUID();
        if (restoring.containsKey(id)) {
            Fx.tell(player, "\u00a7c\u00a7oYour Restoration Ritual is already under way!");
            return;
        }
        if (PlayerData.energy(player) > 0) {
            Fx.tell(player, "\u00a7c\u00a7oThe Restoration Book only works while your gem is \u00a7c\u00a7lBROKEN\u00a7c\u00a7o.");
            return;
        }
        List<String> types = Lifecycle.enabledGems();
        types.removeIf(type -> Gems.get(type) == null);
        if (types.isEmpty()) {
            Fx.tell(player, "\u00a7c\u00a7oNo gems are available to restore to!");
            return;
        }
        String type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        String current = GemItems.activeGem(player);
        int tier = current.isEmpty() ? 1 : Gems.tierOf(current);
        book.shrink(1);
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (GemItems.isGem(GemItems.idOf(player.getInventory().getItem(i)))) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
        ServerLevel level = Fx.level(player);
        broadcast(player, " \u00a77has begun a \u00a75\u00a7lRestoration Ritual\u00a77! The sky darkens...");
        int ticks = Rituals.restoration(player, type, tier);
        restoring.put(id, level.getGameTime() + ticks);
        pending.put(id, type + "_gem_t" + tier);
        Stun.freeze(player, (ticks + 19) / 20);
        Scheduler.later(ticks, () -> {
            restoring.remove(id);
            pending.remove(id);
            // The book is spent: a player who left gets the gem stored for their return.
            ServerPlayer now = level.getServer().getPlayerList().getPlayer(id);
            if (now == null) {
                PlayerData.stashGems(player, new java.util.ArrayList<>(List.of(type + "_gem_t" + tier)));
                PlayerData.setOfflineEnergy(id, 5);
                return;
            }
            PlayerData.setEnergy(now, 5);
            ItemStack gem = GemItems.create(type + "_gem_t" + tier, 5);
            if (now.getOffhandItem().isEmpty()) {
                now.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, gem);
            } else {
                Items.give(now, gem);
            }
            Progress.unlock(now, Achievement.REAWAKENING);
            String name = GemItems.displayName(type);
            Fx.tell(now, "\u00a75\u00a7l\u00bb \u00a7fYour gem has been reforged: \u00a7l" + name + " \u00a7f(Tier "
                    + tier + ")\u00a75\u00a7l \u00ab");
            broadcast(now, "\u00a77's gem was reforged as " + name + " \u00a77at \u00a7bPristine\u00a77.");
        });
    }

    private static void broadcast(ServerPlayer player, String rest) {
        if (!Config.getBoolean("restoration.broadcast", true)) {
            return;
        }
        for (ServerPlayer other : Fx.level(player).getServer().getPlayerList().getPlayers()) {
            Fx.tell(other, "\u00a75\u00a7l\u2726 \u00a7d" + player.getScoreboardName() + rest);
        }
    }

    @Override
    boolean cancelsDamage(ServerPlayer victim, DamageSource source, float amount) {
        return restoring.containsKey(victim.getUUID());
    }

    // ---- tempered mace ----

    /** Twice the durability. */
    @Override
    void tick(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (player.tickCount % 20 == 0 && GemItems.idOf(held).equals("mace_limited") && held.getMaxDamage() == 500) {
            held.set(DataComponents.MAX_DAMAGE, 1000);
        }
    }

    /** One full strike a minute. */
    @Override
    float outgoing(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        if (source.getDirectEntity() != attacker || !GemItems.idOf(attacker.getMainHandItem()).equals("mace_limited")) {
            return amount;
        }
        long now = attacker.level().getGameTime();
        long ready = maceReady.getOrDefault(attacker.getUUID(), 0L);
        if (ready > now) {
            Hud.send(attacker, "\u00a7cTempered Mace Cooldown: \u00a7e" + ((ready - now) / 20 + 1) + "s remaining!");
            Fx.soundTo(attacker, "item.shield.block", 0.8, 0.8);
            return 1;
        }
        maceReady.put(attacker.getUUID(), now + 1200);
        Hud.send(attacker, "\u00a76\u26a1 Tempered Mace Strike unleashed! \u00a77(60s cooldown)");
        Fx.sound(attacker, "block.anvil.land", 0.6, 1.5);
        return amount;
    }

    @Override
    void stop(MinecraftServer server) {
        // A ritual cut short by shutdown still delivers: the book is already spent.
        pending.forEach((id, gem) -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                PlayerData.stashGems(player, new java.util.ArrayList<>(List.of(gem)));
                PlayerData.setEnergy(player, 5);
            }
        });
        pending.clear();
        reviving.clear();
        restoring.clear();
        maceReady.clear();
    }
}
