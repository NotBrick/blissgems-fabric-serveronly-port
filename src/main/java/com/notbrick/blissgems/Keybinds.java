package com.notbrick.blissgems;

import com.mojang.brigadier.CommandDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** /keybinds: which click runs which ability of the gem the player has, read from their own bindings. */
final class Keybinds {
    private static final List<String> INPUTS = List.of("left_click", "shift_left_click", "right_click",
            "shift_right_click", "swap_hand", "shift_swap_hand");

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("keybinds").executes(context -> {
            show(context.getSource().getPlayerOrException());
            return 1;
        }));
    }

    /** Ability names in slot order: primary, secondary, tertiary, quaternary, quinary. */
    private static List<String> abilities(String type) {
        return switch (type) {
            case "astra" -> List.of("Astral Daggers", "Astral Projection", "Dimensional Drift", "Dimensional Void");
            case "fire" -> List.of("Fireball", "Campfire", "Crisp", "Meteor Shower");
            case "flux" -> List.of("Flux Beam", "Ground", "Flashbang", "Kinetic Burst", "Static Burst");
            case "life" -> List.of("Heart Drainer", "Circle of Life", "Vitality Vortex", "Heart Lock");
            case "puff" -> List.of("Dash", "Breezy Bash", "Group Bash", "Updraft");
            case "speed" -> List.of("Blur", "Speed Storm", "Terminal Velocity", "Gale Clouds", "Lightning Backstab");
            case "strength" -> List.of("Chad Strength", "Frailer", "Shadow Stalker", "Nullify");
            case "wealth" -> List.of("Unfortunate", "Rich Rush", "Item Lock", "Amplification");
            default -> List.of();
        };
    }

    private static String label(String input) {
        return switch (input) {
            case "left_click" -> "LMB";
            case "shift_left_click" -> "Shift + LMB";
            case "right_click" -> "RMB";
            case "shift_right_click" -> "Shift + RMB";
            case "swap_hand" -> "F";
            default -> "Shift + F";
        };
    }

    private static void line(ServerPlayer player, String keys, String ability) {
        Abilities.tell(player, "\u00a7e" + keys + " \u00a78\u2192 \u00a7f" + ability);
    }

    private static void show(ServerPlayer player) {
        String id = GemItems.activeGem(player);
        boolean edge = Relics.holdingEdge(player);
        if (id.isEmpty()) {
            if (edge) {
                Abilities.tell(player, "\u00a7b\u00a7lPrismatic Edge");
                line(player, "Shift + LMB", "Prismatic Beam");
            } else {
                Abilities.tell(player, "\u00a7c\u00a7lYou don't have a gem!");
            }
            return;
        }
        String type = GemItems.type(id);
        int tier = Gems.tierOf(id);
        Map<String, String> bindings = Clicks.bindings(player);
        Abilities.tell(player, "\u00a7d\u00a7l" + GemItems.displayName(type) + " \u00a77(Tier " + tier + ")");

        List<String> names = abilities(type);
        for (int i = 0; i < names.size(); i++) {
            Abilities.Slot slot = Abilities.Slot.values()[i];
            String key = slot.name().toLowerCase(java.util.Locale.ROOT);
            List<String> keys = new ArrayList<>();
            for (String input : INPUTS) {
                String bound = bindings.get(input);
                // F is only a button when it does not move the gem instead.
                if (input.endsWith("swap_hand") && Config.getBoolean("ability-bindings.offhand-swap", true)) {
                    continue;
                }
                if (key.equalsIgnoreCase(bound) || slot == Abilities.Slot.PRIMARY && "main".equalsIgnoreCase(bound)) {
                    keys.add(label(input));
                }
            }
            // Strength and Wealth need Tier 2 for every ability, the rest all but the first.
            boolean burst = type.equals("flux") && slot == Abilities.Slot.QUINARY;
            boolean locked = tier < 2 && !burst && (i > 0 || type.equals("strength") || type.equals("wealth"));
            if (burst && tier < 2) {
                bindings.forEach((input, bound) -> {
                    if ("secondary".equalsIgnoreCase(bound) && INPUTS.contains(input)) {
                        keys.add(label(input));
                    }
                });
            }
            line(player, keys.isEmpty() ? "/bliss ability:" + (i == 0 ? "main" : key) : String.join(" or ", keys),
                    names.get(i) + (locked ? " \u00a78(needs Tier 2)" : ""));
        }

        if (type.equals("astra")) {
            line(player, "Shift + click a mob", "Capture its soul");
            line(player, "/bliss release", "Release a soul");
        } else if (type.equals("flux")) {
            line(player, "/bliss charge", "Charging station");
            line(player, "/bliss conduction", "Conduction (to copper)");
        } else if (type.equals("wealth")) {
            line(player, "/bliss pockets", "Pockets" + (tier < 2 ? " \u00a78(needs Tier 2)" : ""));
        }
        if (edge) {
            line(player, "Shift + LMB", "Prismatic Beam \u00a77(while holding the Prismatic Edge)");
        }
        Abilities.tell(player, "\u00a77Hold the gem in your main hand to click abilities.");
        if (!PlayerData.clickActivation(player)) {
            Abilities.tell(player, "\u00a7cClick abilities are off. Turn them on with \u00a7f/bliss toggle_click");
        }
    }
}
