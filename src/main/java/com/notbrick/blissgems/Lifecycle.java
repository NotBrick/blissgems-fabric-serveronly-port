package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/** Join, death, respawn and the first gem. */
final class Lifecycle {
    static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            Scheduler.later(20, () -> {
                if (player.hasDisconnected()) {
                    return;
                }
                Gems.ASTRA.restore(player);
                // Gems from before an SMP stop, for players who were offline when it happened.
                GemItems.removeOldGems(player);
                // Before anything looks for a gem, so one from the Paper plugin counts.
                if (Config.getBoolean("oraxen-items.fix-on-join", true)) {
                    int fixed = GemItems.fix(player);
                    if (fixed > 0) {
                        BlissGems.LOG.info("Replaced {} legacy gem item(s) for {}", fixed, player.getScoreboardName());
                    }
                }
                if (Config.getBoolean("fixed-hearts.enabled", false)) {
                    AdminCommands.tenHearts(player, Config.getBoolean("fixed-hearts.respect-external-hearts", true));
                }
                if (player.isAlive()) {
                    restore(player);
                }
                Protection.enforceOneGem(player);
                if (!PlayerData.receivedFirstGem(player) && !Protection.hasGem(player)) {
                    if (PlayerData.smpStarted()) {
                        Scheduler.later(20, () -> firstGem(player));
                    } else {
                        Config.send(player, "smp-not-started");
                    }
                }
            });
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            // A totem is about to save them: leave their gems where they are.
            if (entity instanceof ServerPlayer player && !totemWillSave(player, source)) {
                // Before the gems are taken out: a saved player never dies.
                if (Gems.RELICS.revive(player)) {
                    return true;
                }
                beforeDeath(player);
            }
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer victim) {
                afterDeath(victim);
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            Gems.RITES.respawned(newPlayer);
            restore(newPlayer);
            Protection.enforceOneGem(newPlayer);
        });
    }

    private static boolean totemWillSave(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
        return !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)
                && (player.getMainHandItem().has(net.minecraft.core.component.DataComponents.DEATH_PROTECTION)
                || player.getOffhandItem().has(net.minecraft.core.component.DataComponents.DEATH_PROTECTION));
    }

    /** Runs while the inventory is still full: takes the gems out before vanilla drops it. */
    private static void beforeDeath(ServerPlayer player) {
        Enchants.stripAll(player);
        Events.leave(player);
        String gem = GemItems.activeGem(player);
        if (gem.endsWith("_t2") && Config.getBoolean("gems.drop-upgrader-on-tier2-death", false)) {
            drop(player, GemItems.create("gem_upgrader", 0));
        }
        Items.loseUpgraderCharges(player);
        if (!Protection.enabled()) {
            return;
        }
        List<String> droppable = Config.getList("gems.droppable-on-death");
        List<String> saved = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            String id = GemItems.idOf(player.getInventory().getItem(i));
            if (GemItems.isGem(id) && !droppable.contains(id) && !droppable.contains(GemItems.type(id))) {
                saved.add(id);
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
        String carried = GemItems.idOf(player.containerMenu.getCarried());
        if (GemItems.isGem(carried) && !droppable.contains(carried) && !droppable.contains(GemItems.type(carried))) {
            saved.add(carried);
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        if (!saved.isEmpty()) {
            PlayerData.stashGems(player, saved);
        }
    }

    private static void restore(ServerPlayer player) {
        for (String id : PlayerData.takeStashedGems(player)) {
            Items.give(player, GemItems.create(id, PlayerData.energy(player)));
        }
    }

    private static void afterDeath(ServerPlayer victim) {
        // A player who recently hit them counts as the killer, even if a fall or lava finished them off.
        ServerPlayer killer = victim.getKillCredit() instanceof ServerPlayer other && other != victim ? other : null;
        if (killer == null && !Config.getBoolean("energy.natural-death-loss", true)) {
            return;
        }
        int before = PlayerData.energy(victim);
        boolean hadEnergy = before > 0;
        PlayerData.addEnergy(victim, -Config.getInt("energy.loss-on-death", 1));
        if (killer == null && Config.getBoolean("energy.natural-death-drop", false)) {
            dropEnergy(victim, before - PlayerData.energy(victim));
        }
        if (PlayerData.energy(victim) <= 0 && Config.getBoolean("energy.ban-on-zero-energy", false)
                && !Gems.RITES.isReviving(victim)) {
            run(victim, "ban " + victim.getScoreboardName() + " You have been banned for reaching 0 energy!");
        }
        if (killer == null) {
            return;
        }
        if (hadEnergy) {
            int gain = Config.getInt("energy.gain-on-kill", 1);
            int had = PlayerData.energy(killer);
            PlayerData.addEnergy(killer, gain);
            // Only what the killer had no room for ends up on the floor.
            if (Config.getBoolean("energy-bottle.drop-enabled", true)) {
                dropEnergy(victim, gain - (PlayerData.energy(killer) - had));
            }
        }
        if (Config.getBoolean("pvp.drop-head-on-kill", true)) {
            run(victim, "execute in " + victim.level().dimension().identifier() + " run summon minecraft:item "
                    + victim.getX() + " " + victim.getY() + " " + victim.getZ()
                    + " {Item:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:profile\":{name:\""
                    + victim.getGameProfile().name() + "\"}}}}");
        }
    }

    private static void run(ServerPlayer about, String command) {
        MinecraftServer server = ((ServerLevel) about.level()).getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    /** One energy bottle per point of energy, where the player died. */
    private static void dropEnergy(ServerPlayer at, int amount) {
        for (int i = 0; i < amount; i++) {
            drop(at, GemItems.create("energy_bottle", 0));
        }
    }

    private static void drop(ServerPlayer at, ItemStack stack) {
        ItemEntity item = new ItemEntity(at.level(), at.getX(), at.getY() + 0.5, at.getZ(), stack);
        item.setDefaultPickUpDelay(); // or a killer standing there takes it before anyone sees it
        at.level().addFreshEntity(item);
    }

    static void startSmp(MinecraftServer server) {
        PlayerData.startSmp();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!PlayerData.receivedFirstGem(player) && !Protection.hasGem(player)) {
                firstGem(player);
            }
        }
    }

    /** The reverse of startSmp: energy reset, gems gone, ready to be started again. */
    static void stopSmp(MinecraftServer server) {
        Gems.RITES.cancel();
        Rituals.cancel();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // Ends running abilities the same way logging out does, before the gems go.
            Enchants.stripAll(player);
            Events.leave(player);
        }
        PlayerData.stopSmp();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            GemItems.removeOldGems(player);
            GemItems.refresh(player);
            Network.sendGemData(player);
        }
        List<ItemEntity> dropped = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (var entity : level.getAllEntities()) {
                if (entity instanceof ItemEntity item && GemItems.isOldGem(item.getItem())) {
                    dropped.add(item);
                }
            }
        }
        dropped.forEach(ItemEntity::discard);
    }

    private static void firstGem(ServerPlayer player) {
        if (!PlayerData.smpStarted() || Rituals.running(player)) {
            return;
        }
        List<String> types = enabledGems();
        if (types.isEmpty()) {
            return;
        }
        String type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        Abilities.tell(player, "\u00a7d\u00a7lWELCOME TO BLISSGEMS!");
        Abilities.tell(player, "\u00a77\u00a7oThe ancient gem ritual begins...");
        Abilities.tell(player, "\u00a77\u00a7oYour destiny is being forged...");
        Rituals.gem(player, type, 1);
        int season = PlayerData.season();
        Scheduler.later(60, () -> {
            // Checked again: another path may have given a gem in the meantime.
            if (season != PlayerData.season() || player.hasDisconnected() || PlayerData.receivedFirstGem(player)
                    || Protection.hasGem(player)) {
                return;
            }
            Items.give(player, GemItems.create(type + "_gem_t1", PlayerData.energy(player)));
            PlayerData.markFirstGem(player);
            if (!Config.send(player, "first-gem-received", "gem", GemItems.displayName(type))) {
                Abilities.tell(player, "\u00a7d\u00a7l\u00bb \u00a7fYour gem has been chosen: \u00a7l"
                        + GemItems.displayName(type));
            }
        });
    }

    static List<String> enabledGems() {
        List<String> types = new ArrayList<>();
        for (Map.Entry<String, String> entry : Config.getStrings("gems.enabled").entrySet()) {
            if (entry.getValue().equals("true")) {
                types.add(entry.getKey());
            }
        }
        return types;
    }
}
