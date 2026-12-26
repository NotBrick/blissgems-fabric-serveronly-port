package com.notbrick.blissgems;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

/** Kill, death and play time stats, and achievements. Saved with the rest of the player data. */
final class Progress {
    private static final Map<UUID, Long> JOINED = new HashMap<>();
    private static final Map<UUID, Long> LAST_HIT = new HashMap<>();

    static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            PlayerData.rememberName(player);
            JOINED.put(player.getUUID(), System.currentTimeMillis());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            Long since = JOINED.remove(player.getUUID());
            if (since != null) {
                PlayerData.addPlayTime(player, System.currentTimeMillis() - since);
            }
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer && source.getEntity() instanceof ServerPlayer) {
                LAST_HIT.put(entity.getUUID(), System.currentTimeMillis());
            }
        });
        // As in the plugin, only deaths with a player behind them are counted.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) {
                return;
            }
            Long hit = LAST_HIT.remove(victim.getUUID());
            if (victim.getKillCredit() instanceof ServerPlayer killer && killer != victim) {
                if (hit != null && System.currentTimeMillis() - hit < 3000 && !GemItems.activeGem(killer).isEmpty()) {
                    PlayerData.addKill(killer);
                }
                PlayerData.addDeath(victim);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PlayerData.saveIfDirty();
            JOINED.clear();
            LAST_HIT.clear();
        });
    }

    static long playTime(ServerPlayer player) {
        Long since = JOINED.get(player.getUUID());
        return PlayerData.playTime(player) + (since == null ? 0 : System.currentTimeMillis() - since);
    }

    static void unlock(ServerPlayer player, Achievement achievement) {
        if (!PlayerData.unlock(player, achievement.name())) {
            return;
        }
        Fx.tell(player, "\u00a76\u00a7l\u2b50 ACHIEVEMENT UNLOCKED! \u00a7e" + achievement.title);
        Fx.tell(player, "\u00a77\u00a7o" + achievement.description);
        Fx.soundTo(player, "ui.toast.challenge_complete", 0.25, 1.0);
        Fx.particles(player, "totem_of_undying", 1.0, 40, 0.5, 0.1);
    }

    /** Sets progress towards a counted achievement, unlocking it at the target. */
    static void progress(ServerPlayer player, Achievement achievement, int value) {
        PlayerData.setExtra(player, "achievement." + achievement.name(), Integer.toString(value));
        if (value >= achievement.target) {
            unlock(player, achievement);
        }
    }

    static int progress(ServerPlayer player, Achievement achievement) {
        String value = PlayerData.extra(player, "achievement." + achievement.name());
        return value == null ? 0 : Integer.parseInt(value);
    }
}
