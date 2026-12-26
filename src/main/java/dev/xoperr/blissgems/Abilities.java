package dev.xoperr.blissgems;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.level.ServerPlayer;

/** Shared entry point for /bliss ability:* and the keybind channel. */
final class Abilities {
    enum Slot { PRIMARY, SECONDARY, TERTIARY, QUATERNARY }

    static void use(ServerPlayer player, Slot slot) {
        String gem = GemItems.activeGem(player);
        if (gem.isEmpty()) {
            tell(player, "\u00a7c\u00a7lYou don't have a gem!");
            return;
        }
        if (PlayerData.energy(player) < 2) {
            tell(player, "\u00a7cNot enough energy to use this ability!");
            return;
        }
        if (!gem.startsWith("puff_")) {
            tell(player, "\u00a7eThis gem's abilities are not ported to Fabric yet.");
            return;
        }
        PuffGem.use(player, gem.endsWith("_t2") ? 2 : 1, slot);
    }

    static boolean ready(ServerPlayer player, String key) {
        return PlayerData.remainingSeconds(player, key) == 0;
    }

    static void showCooldowns(ServerPlayer player) {
        if (!GemItems.activeGem(player).startsWith("puff_")) {
            return;
        }
        StringBuilder line = new StringBuilder();
        for (String key : List.of("puff-dash", "puff-breezy-bash", "puff-group-bash", "puff-updraft")) {
            int left = PlayerData.remainingSeconds(player, key);
            if (left > 0) {
                line.append(line.isEmpty() ? "" : "  ").append("\u00a7f").append(key.substring(5))
                        .append(" \u00a7c").append(left).append('s');
            }
        }
        if (!line.isEmpty()) {
            player.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(line.toString())));
        }
    }

    static void tell(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
    }
}
