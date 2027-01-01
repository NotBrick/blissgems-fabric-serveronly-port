package com.notbrick.blissgems;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.IntBinaryOperator;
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

        root.then(Commands.literal("conduction").executes(context -> {
            Gems.FLUX.conduction(context.getSource().getPlayerOrException());
            return 1;
        }));
        root.then(Commands.literal("charge").executes(context -> {
            Gems.FLUX.station(context.getSource().getPlayerOrException());
            return 1;
        }));
        root.then(Commands.literal("setwatts").requires(BlissCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("watts", DoubleArgumentType.doubleArg(0))
                                .executes(context -> {
                                    ServerPlayer target = EntityArgument.getPlayer(context, "player");
                                    FluxGem.setWatts(target, DoubleArgumentType.getDouble(context, "watts"));
                                    String watts = String.format(Locale.ROOT, "%,.0f", FluxGem.watts(target));
                                    say(context, "\u00a7aSet \u00a7e" + target.getScoreboardName()
                                            + "\u00a7a's Flux Gem energy to \u00a7b" + watts + " Watts\u00a7a.");
                                    Fx.tell(target, "\u00a7b\ud83d\udd2e \u00a7aAn administrator updated your Flux "
                                            + "Gem energy to \u00a7b" + watts + " Watts\u00a7a.");
                                    return 1;
                                }))));
        root.then(Commands.literal("getwatts")
                .executes(context -> {
                    ServerPlayer self = context.getSource().getPlayerOrException();
                    return watts(context, self);
                })
                .then(Commands.argument("player", EntityArgument.player()).executes(context -> {
                    ServerPlayer target = EntityArgument.getPlayer(context, "player");
                    if (target != context.getSource().getPlayer() && !isAdmin(context.getSource())) {
                        say(context, "\u00a7cYou don't have permission to view other players' energy!");
                        return 0;
                    }
                    return watts(context, target);
                })));

        root.then(Commands.literal("give").requires(BlissCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("item", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    List<String> names = new ArrayList<>(GemItems.ids());
                                    names.addAll(gemTypes());
                                    return SharedSuggestionProvider.suggest(names, builder);
                                })
                                .executes(context -> give(context, 1))
                                .then(Commands.argument("tier", IntegerArgumentType.integer())
                                        .executes(context -> give(context,
                                                IntegerArgumentType.getInteger(context, "tier")))))));

        root.then(Commands.literal("energy")
                .executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    int energy = PlayerData.energy(player);
                    int max = Config.getInt("energy.max-energy", 10);
                    StringBuilder bar = new StringBuilder();
                    for (int i = 0; i < max; i++) {
                        bar.append(i < energy ? "\u00a7a\u2588" : "\u00a77\u2588");
                    }
                    Config.send(player, "energy-info-header");
                    Config.send(player, "energy-info-line1", "energyBar", bar, "energy", energy);
                    Config.send(player, "energy-info-line2", "state", stateName(energy));
                    return 1;
                })
                .then(Commands.argument("player", EntityArgument.player()).requires(BlissCommands::isAdmin)
                        .then(energyChange("set", "energy-set", (old, amount) -> amount))
                        .then(energyChange("add", "energy-added", Integer::sum))
                        .then(energyChange("remove", "energy-removed", (old, amount) -> Math.max(0, old - amount)))
                        .then(Commands.argument("value", IntegerArgumentType.integer(0, 1000))
                                .executes(context -> {
                                    PlayerData.setEnergy(EntityArgument.getPlayer(context, "player"),
                                            IntegerArgumentType.getInteger(context, "value"));
                                    return 1;
                                }))));

        root.then(Commands.literal("energystages").requires(BlissCommands::isAdmin)
                .executes(context -> {
                    context.getSource().sendSystemMessage(Component.literal(
                            "\u00a77Energy stages: " + (Stages.enabled() ? "\u00a7aon" : "\u00a7coff")));
                    return 1;
                })
                .then(Commands.argument("enabled", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                        .executes(context -> {
                            boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(context, "enabled");
                            Config.set("energy.stages.enabled", on);
                            context.getSource().sendSystemMessage(Component.literal(
                                    on ? "\u00a7aEnergy stages enabled." : "\u00a7cEnergy stages disabled."));
                            return 1;
                        })));

        var drops = Commands.literal("energydrops").requires(BlissCommands::isAdmin)
                .executes(context -> showEnergyDrops(context.getSource()));
        for (String[] option : new String[][] {
                {"naturaldrop", "energy.natural-death-drop"},
                {"naturalloss", "energy.natural-death-loss"},
                {"maxdrop", "energy-bottle.drop-enabled"}}) {
            drops.then(Commands.literal(option[0])
                    .then(Commands.argument("enabled", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                            .executes(context -> {
                                Config.set(option[1],
                                        com.mojang.brigadier.arguments.BoolArgumentType.getBool(context, "enabled"));
                                return showEnergyDrops(context.getSource());
                            })));
        }
        root.then(drops);

        root.then(Commands.literal("update").requires(BlissCommands::isAdmin).executes(context -> {
            var source = context.getSource();
            source.sendSystemMessage(Component.literal("\u00a77Checking GitHub (running build "
                    + Updater.currentBuild() + ")..."));
            Updater.check(message -> source.getServer().execute(
                    () -> source.sendSystemMessage(Component.literal("\u00a77" + message))));
            return 1;
        }));

        root.then(Commands.literal("info").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            String gem = GemItems.activeGem(player);
            if (gem.isEmpty()) {
                Config.send(player, "no-active-gem");
                return 0;
            }
            int energy = PlayerData.energy(player);
            Config.send(player, "gem-info", "gem", GemItems.displayName(GemItems.type(gem)),
                    "tier", Gems.tierOf(gem), "energy", energy, "state", stateName(energy));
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
            GemItems.load();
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
                }))
                .then(Commands.literal("stop").executes(context -> {
                    if (!PlayerData.smpStarted()) {
                        context.getSource().sendSystemMessage(
                                Component.literal("\u00a7cThe SMP has not been started."));
                        return 0;
                    }
                    Lifecycle.stopSmp(context.getSource().getServer());
                    context.getSource().sendSystemMessage(Component.literal(
                            "\u00a7aSMP stopped. Energy reset and gems removed. "
                                    + "Run /bliss smp start to begin again."));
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

        AdminCommands.register(dispatcher);

        Keybinds.register(dispatcher);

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
                    String them = other.getScoreboardName();
                    if (self == other) {
                        Abilities.tell(self, "\u00a7cYou already trust yourself!");
                        return 0;
                    }
                    boolean trusting = PlayerData.trusts(self, other);
                    PlayerData.setTrusted(self, other, value);
                    if (value) {
                        Abilities.tell(self, "\u00a7aYou now trust \u00a7l" + them
                                + "\u00a7r\u00a7a! Your gem abilities will not harm them.");
                        Abilities.tell(other, "\u00a7a" + self.getScoreboardName()
                                + " \u00a7anow trusts you! Their gem abilities will not harm you.");
                    } else if (trusting) {
                        Abilities.tell(self, "\u00a7cYou no longer trust \u00a7l" + them
                                + "\u00a7r\u00a7c! Your gem abilities can now harm them.");
                        Abilities.tell(other, "\u00a7c" + self.getScoreboardName()
                                + " \u00a7cno longer trusts you! Their gem abilities can now harm you.");
                    } else {
                        Abilities.tell(self, "\u00a7cYou were not trusting " + them + "!");
                    }
                    return 1;
                })));
    }

    private static void say(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendSystemMessage(Component.literal(message));
    }

    static String stateName(int energy) {
        return switch (Math.max(0, Math.min(10, energy))) {
            case 0 -> "\u00a7c\u00a7lBROKEN";
            case 1 -> "\u00a74Ruined";
            case 2 -> "\u00a76Shattered";
            case 3 -> "\u00a7e\u03a9Cracked";
            case 4 -> "\u00a7aS\u03baratched";
            case 5 -> "\u00a7bPristine";
            default -> "\u00a7d\u00a7lPristine \u00a75+" + (Math.min(10, energy) - 5);
        };
    }

    private static LiteralArgumentBuilder<CommandSourceStack> energyChange(String name, String message,
                                                                        IntBinaryOperator change) {
        return Commands.literal(name).then(Commands.argument("amount", IntegerArgumentType.integer(0, 1000))
                .executes(context -> {
                    ServerPlayer target = EntityArgument.getPlayer(context, "player");
                    int amount = IntegerArgumentType.getInteger(context, "amount");
                    PlayerData.setEnergy(target, change.applyAsInt(PlayerData.energy(target), amount));
                    ServerPlayer sender = context.getSource().getPlayer();
                    if (sender != null) {
                        Config.send(sender, message, "player", target.getScoreboardName(), "amount", amount);
                    } else {
                        say(context, target.getScoreboardName() + " now has " + PlayerData.energy(target) + " energy.");
                    }
                    return 1;
                }));
    }

    private static int watts(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        double watts = FluxGem.watts(target);
        double max = FluxGem.maxWatts();
        say(context, "\u00a7b\ud83d\udd2e \u00a76\u00a7lFlux Energy Status for \u00a7e" + target.getScoreboardName()
                + "\u00a76:");
        say(context, String.format(Locale.ROOT, "\u00a7f  Battery: \u00a7b%,.0f \u00a77/ \u00a7b%,.0f W "
                + "\u00a7a(%.2f%%)", watts, max, watts / max * 100));
        say(context, String.format(Locale.ROOT, "\u00a7f  Beam Charge: \u00a7e%.1f%%", FluxGem.charge(target)));
        say(context, "\u00a7f  Charging State: " + (Gems.FLUX.charging(target) ? "\u00a7aCharging" : "\u00a7cIdle"));
        return 1;
    }

    private static List<String> gemTypes() {
        return GemItems.ids().stream().filter(id -> id.endsWith("_gem_t1")).map(GemItems::type).toList();
    }

    /** A gem type and tier, as in the plugin, or any item id. */
    private static int give(CommandContext<CommandSourceStack> context, int tier) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        String id = StringArgumentType.getString(context, "item").toLowerCase(Locale.ROOT);
        ServerPlayer sender = context.getSource().getPlayer();
        if (gemTypes().contains(id)) {
            if (tier < 1 || tier > 2) {
                if (sender != null) {
                    Config.send(sender, "invalid-tier");
                } else {
                    say(context, "Invalid tier! Use 1 or 2.");
                }
                return 0;
            }
            String type = id;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                if (Protection.isGemStack(player.getInventory().getItem(i))) {
                    player.getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
            Items.give(player, GemItems.create(type + "_gem_t" + tier, PlayerData.energy(player)));
            if (sender != null) {
                Config.send(sender, "gem-given", "player", player.getScoreboardName(),
                        "gem", GemItems.displayName(type), "tier", tier);
            } else {
                say(context, "Gave " + player.getScoreboardName() + " a " + GemItems.displayName(type));
            }
            return 1;
        }
        ItemStack stack = GemItems.create(id, PlayerData.energy(player));
        if (stack.isEmpty()) {
            say(context, "\u00a7cUnknown item: " + id);
            return 0;
        }
        // A second gem replaces the current one when only one is allowed.
        if (GemItems.isGem(id) && Protection.singleGem() && GemItems.replace(player, id)) {
            return 1;
        }
        Items.give(player, stack);
        return 1;
    }

    private static int showEnergyDrops(net.minecraft.commands.CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("\u00a77naturaldrop: \u00a7f"
                + Config.getBoolean("energy.natural-death-drop", false)
                + "\u00a77, naturalloss: \u00a7f" + Config.getBoolean("energy.natural-death-loss", true)
                + "\u00a77, maxdrop: \u00a7f" + Config.getBoolean("energy-bottle.drop-enabled", true)));
        return 1;
    }
}
