package com.notbrick.blissgems;

import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** The action bar, laid out like the plugin's CooldownDisplayManager. */
final class Hud {
    private static final FontDescription FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("bliss", "hud"));

    static void send(ServerPlayer player, String legacy) {
        player.connection.send(new ClientboundSetActionBarTextPacket(Text.legacy(legacy, FONT)));
    }

    static void show(ServerPlayer player) {
        String gem = GemItems.idOf(player.getMainHandItem());
        if (!GemItems.isGem(gem)) {
            gem = GemItems.idOf(player.getOffhandItem());
        }
        boolean edge = Relics.holdingEdge(player);
        if (!GemItems.isGem(gem)) {
            if (edge) {
                send(player, prismatic(player));
            }
            return;
        }
        for (Gem any : Gems.all()) {
            if (any.charging(player)) {
                return;
            }
        }
        boolean tier2 = gem.endsWith("_t2");
        String line = switch (GemItems.type(gem)) {
            case "astra" -> astra(player, tier2);
            case "fire" -> fire(player, tier2);
            case "flux" -> flux(player, tier2);
            case "life" -> life(player, tier2);
            case "puff" -> puff(player, tier2);
            case "speed" -> speed(player, tier2);
            case "strength" -> strength(player, tier2);
            case "wealth" -> wealth(player, tier2);
            default -> "";
        };
        if (PlayerData.energy(player) == 0) {
            line = line.isEmpty() ? "\u00a7c\u00a7lBROKEN" : "\u00a7c\u00a7lBROKEN \u00a78| " + line;
        }
        if (edge) {
            line = line.isEmpty() ? prismatic(player) : line + " \u00a78| " + prismatic(player);
        }
        if (!line.isEmpty()) {
            send(player, line);
        }
    }

    private static String prismatic(ServerPlayer player) {
        int left = Gems.RELICS.beamSeconds(player);
        return "\u00a7b\u2726 " + (left > 0 ? "\u00a7c" + left + "s" : "\u00a7aReady");
    }

    private static String astra(ServerPlayer player, boolean tier2) {
        String line = "\ue010 " + status(player, "astra-daggers");
        if (tier2) {
            line += "  \u00a75(\u2726)  \ue011 " + status(player, "astra-projection");
        }
        return line;
    }

    private static String fire(ServerPlayer player, boolean tier2) {
        String line = "\ue012 " + status(player, "fire-fireball");
        if (tier2) {
            line += " \u00a7c| \ue013 " + status(player, "fire-campfire")
                    + " \u00a7c| \u00a7c\u2726 " + status(player, "fire-crisp")
                    + " \u00a7c| \u00a7c\u2726 " + status(player, "fire-meteor-shower");
        }
        return line;
    }

    private static String flux(ServerPlayer player, boolean tier2) {
        String line = "\ue014 " + status(player, "flux-beam")
                + " \u00a7b| \u2726 " + status(player, "flux-static-burst");
        if (tier2) {
            int flash = Abilities.remaining(player, "flux-flashbang");
            int kinetic = Abilities.remaining(player, "flux-kinetic-burst");
            if (flash > 0 && kinetic > 0) {
                line += " \u00a7b(" + flash + "s\u00a77|" + kinetic + "s) ";
            } else if (flash > 0 || kinetic > 0) {
                line += " \u00a7b(" + Math.max(flash, kinetic) + "s) ";
            } else {
                line += "  \u00a7b(\u26a1)  ";
            }
            line += "\ue015 " + status(player, "flux-ground");
        }
        return line;
    }

    private static String life(ServerPlayer player, boolean tier2) {
        String line = "\ue016 " + status(player, "life-drainer");
        if (tier2) {
            line += pair(player, "\u00a7d", "life-vitality-vortex", "life-heart-lock", "\u2764")
                    + "\ue017 " + status(player, "life-circle-of-life");
        }
        return line;
    }

    private static String puff(ServerPlayer player, boolean tier2) {
        String line = "\ue018 " + status(player, "puff-dash");
        int jump = Abilities.remaining(player, "puff-double-jump");
        if (jump > 0) {
            line += " \u00a7f\u2191" + jump + "s";
        }
        if (tier2) {
            int group = Abilities.remaining(player, "puff-group-bash");
            line += group > 0 ? " \u00a7f(" + group + "s) " : "  \u00a7f(\u2728)  ";
            line += "\ue019 " + status(player, "puff-breezy-bash");
        }
        return line;
    }

    private static String speed(ServerPlayer player, boolean tier2) {
        int charges = Gems.SPEED.blurCharges(player);
        String line = "\ue01a " + (charges > 0 ? "\u00a7e(" + charges + "/"
                + Config.getInt("abilities.blur.strikes", 5) + ")" : status(player, "speed-blur"));
        if (tier2) {
            String terminal = compact(player, "speed-terminal");
            line += terminal.equals("\u2022") ? "  \u00a7a(\u26a1)  " : " \u00a7a(" + terminal + ") ";
            line += "\ue01b " + status(player, "speed-storm");
        }
        return line;
    }

    private static String strength(ServerPlayer player, boolean tier2) {
        String line = "\ue01c " + status(player, "strength-chad");
        if (tier2) {
            String stalker = compact(player, "strength-shadow-stalker");
            line += stalker.equals("\u2022") ? "  \u00a76(\ud83d\udcaa)  " : " \u00a76(" + stalker + ") ";
            line += "\ue01d " + status(player, "strength-frailer");
        }
        return line;
    }

    private static String wealth(ServerPlayer player, boolean tier2) {
        String line = "\ue01e " + status(player, "wealth-unfortunate");
        if (tier2) {
            line += pair(player, "\u00a7e", "wealth-item-lock", "wealth-amplification", "\ud83d\udcb0")
                    + "\ue01f " + status(player, "wealth-rich-rush");
        }
        return line;
    }

    /** The two extra abilities between a gem's two icons. */
    private static String pair(ServerPlayer player, String color, String first, String second, String idle) {
        String a = compact(player, first);
        String b = compact(player, second);
        boolean hasA = !a.equals("\u2022");
        boolean hasB = !b.equals("\u2022");
        if (hasA && hasB) {
            return " " + color + "(" + a + "\u00a77|" + b + ") ";
        }
        if (hasA || hasB) {
            return " " + color + "(" + (hasA ? a : b) + ") ";
        }
        return "  " + color + "(" + idle + ")  ";
    }

    private static String compact(ServerPlayer player, String key) {
        if (Abilities.isActive(player, key)) {
            return "Act";
        }
        int left = Abilities.remaining(player, key);
        return left > 0 ? left + "s" : "\u2022";
    }

    static String status(ServerPlayer player, String key) {
        if (Abilities.isActive(player, key)) {
            return "\u00a7eActive";
        }
        int left = Abilities.remaining(player, key);
        return left > 0 ? "\u00a7c" + left + "s" : "\u00a7aReady";
    }
}
