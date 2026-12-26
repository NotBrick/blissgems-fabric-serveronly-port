package dev.xoperr.blissgems;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;

final class BlissCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("bliss");

        ability(root, "ability:main", Abilities.Slot.PRIMARY);
        ability(root, "ability:secondary", Abilities.Slot.SECONDARY);
        ability(root, "ability:tertiary", Abilities.Slot.TERTIARY);
        ability(root, "ability:quaternary", Abilities.Slot.QUATERNARY);
        ability(root, "ability:quinary", Abilities.Slot.QUINARY);
        ability(root, "ability:senary", Abilities.Slot.SENARY);

        root.then(Commands.literal("release").executes(context -> {
            Gems.ASTRA.release(context.getSource().getPlayerOrException());
            return 1;
        }));
        root.then(Commands.literal("souls").executes(context -> {
            Gems.ASTRA.listSouls(context.getSource().getPlayerOrException());
            return 1;
        }));

        root.then(Commands.literal("give").requires(BlissCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("item", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(GemItems.ids(), builder))
                                .executes(BlissCommands::give))));

        root.then(Commands.literal("energy").requires(BlissCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("value", IntegerArgumentType.integer(0, 1000))
                                .executes(context -> {
                                    PlayerData.setEnergy(EntityArgument.getPlayer(context, "player"),
                                            IntegerArgumentType.getInteger(context, "value"));
                                    return 1;
                                }))));

        root.then(Commands.literal("info").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String gem = GemItems.activeGem(player);
            Abilities.tell(player, "\u00a76Gem: \u00a7f" + (gem.isEmpty() ? "none" : gem)
                    + " \u00a76Energy: \u00a7f" + PlayerData.energy(player));
            return 1;
        }));

        root.then(Commands.literal("toggle_click").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            Config.send(player, PlayerData.toggleClickActivation(player)
                    ? "click-activation-enabled" : "click-activation-disabled");
            return 1;
        }));

        root.then(Commands.literal("reload").requires(BlissCommands::isAdmin).executes(context -> {
            boolean ok = Config.load();
            if (ok) {
                Recipes.apply(context.getSource().getServer());
            }
            context.getSource().sendSystemMessage(Component.literal(
                    ok ? "\u00a7aBlissGems config reloaded." : "\u00a7cconfig.yml has an error, see the server log."));
            return ok ? 1 : 0;
        }));

        root.then(Commands.literal("withdraw").executes(context -> {
            Items.withdraw(context.getSource().getPlayerOrException());
            return 1;
        }));

        root.then(Commands.literal("smp").requires(BlissCommands::isAdmin)
                .then(Commands.literal("start").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayer();
                    if (PlayerData.smpStarted()) {
                        if (player != null) {
                            Config.send(player, "smp-already-started");
                        }
                        return 0;
                    }
                    Lifecycle.startSmp(context.getSource().getServer());
                    if (player != null) {
                        Config.send(player, "smp-started");
                    }
                    return 1;
                })));

        root.then(Commands.literal("ability").executes(context -> {
            listBindings(context.getSource().getPlayerOrException());
            return 1;
        }));

        root.then(Commands.literal("set_ability")
                .then(Commands.literal("reset").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    PlayerData.setBindings(player, null);
                    Abilities.tell(player, "\u00a7aAbility bindings reset to defaults.");
                    return 1;
                }))
                .then(Commands.argument("slot", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(SLOTS, builder))
                        .then(Commands.argument("input", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(inputs(), builder))
                                .executes(BlissCommands::setAbility))));

        trust(root, "trust", true);
        trust(root, "untrust", false);

        MoreCommands.add(root);

        LiteralCommandNode<CommandSourceStack> node = dispatcher.register(root);
        dispatcher.register(Commands.literal("bg").redirect(node));
        dispatcher.register(Commands.literal("gems").redirect(node));
    }

    private static final List<String> SLOTS = List.of("primary", "secondary", "tertiary", "quaternary", "quinary", "senary");

    /** F is only bindable when it is not reserved for moving the gem. */
    private static List<String> inputs() {
        List<String> inputs = new ArrayList<>(
                List.of("right_click", "shift_right_click", "left_click", "shift_left_click", "none"));
        if (!Config.getBoolean("ability-bindings.offhand-swap", true)) {
            inputs.add("swap_hand");
            inputs.add("shift_swap_hand");
        }
        return inputs;
    }

    private static void listBindings(ServerPlayer player) {
        Map<String, String> bindings = Clicks.bindings(player);
        Abilities.tell(player, "\u00a7d\u00a7lYour Ability Bindings");
        for (String slot : SLOTS) {
            String input = bindings.entrySet().stream().filter(entry -> entry.getValue().equals(slot))
                    .map(Map.Entry::getKey).findFirst().orElse("unbound");
            Abilities.tell(player, "\u00a77" + slot + " \u00a78\u2192 \u00a7f" + input);
        }
        Abilities.tell(player, "\u00a77Change with \u00a7f/bliss set_ability <slot> <input>");
    }

    private static int setAbility(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String slot = StringArgumentType.getString(context, "slot");
        String input = StringArgumentType.getString(context, "input");
        if (!SLOTS.contains(slot) || !inputs().contains(input)) {
            Abilities.tell(player, "\u00a7cSlots: " + String.join(", ", SLOTS)
                    + ". Inputs: " + String.join(", ", inputs()));
            return 0;
        }
        Map<String, String> bindings = new LinkedHashMap<>(Clicks.bindings(player));
        bindings.values().removeIf(slot::equals);
        if (!input.equals("none")) {
            bindings.put(input, slot);
        }
        PlayerData.setBindings(player, bindings);
        listBindings(player);
        return 1;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static void ability(LiteralArgumentBuilder<CommandSourceStack> root, String name, Abilities.Slot slot) {
        root.then(Commands.literal(name).executes(context -> {
            Abilities.use(context.getSource().getPlayerOrException(), slot);
            return 1;
        }));
    }

    private static void trust(LiteralArgumentBuilder<CommandSourceStack> root, String name, boolean value) {
        root.then(Commands.literal(name)
                .then(Commands.argument("player", EntityArgument.player()).executes(context -> {
                    ServerPlayer self = context.getSource().getPlayerOrException();
                    ServerPlayer other = EntityArgument.getPlayer(context, "player");
                    PlayerData.setTrusted(self, other, value);
                    Abilities.tell(self, "\u00a7a" + name + ": " + other.getScoreboardName());
                    return 1;
                })));
    }

    private static int give(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        String id = StringArgumentType.getString(context, "item");
        ItemStack stack = GemItems.create(id, PlayerData.energy(player));
        if (stack.isEmpty()) {
            Abilities.tell(context.getSource().getPlayerOrException(), "\u00a7cUnknown item: " + id);
            return 0;
        }
        // A second gem replaces the current one when only one is allowed.
        if (GemItems.isGem(id) && Protection.singleGem() && GemItems.replace(player, id)) {
            return 1;
        }
        Items.give(player, stack);
        return 1;
    }
}
