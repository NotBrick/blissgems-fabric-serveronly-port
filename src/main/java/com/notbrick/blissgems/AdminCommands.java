package com.notbrick.blissgems;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** bannable, normalise, amplify, autosmelt, enchantlimit, spawnvillager. */
final class AdminCommands {
    static void add(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("bannable").requires(AdminCommands::isAdmin)
                .executes(context -> {
                    context.getSource().sendSystemMessage(Component.literal("\u00a77Ban on zero energy: "
                            + (Config.getBoolean("energy.ban-on-zero-energy", false)
                            ? "\u00a7aEnabled" : "\u00a7cDisabled") + "\u00a77. Use /bliss bannable <true|false>."));
                    return 1;
                })
                .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(context -> {
                    boolean on = BoolArgumentType.getBool(context, "enabled");
                    Config.set("energy.ban-on-zero-energy", on);
                    context.getSource().sendSystemMessage(Component.literal(on
                            ? "\u00a7aBan-on-zero-energy has been enabled!"
                            : "\u00a7cBan-on-zero-energy has been disabled!"));
                    return 1;
                })));

        for (String name : List.of("normalise", "normalize")) {
            root.then(Commands.literal(name).requires(AdminCommands::isAdmin).executes(context -> {
                List<ServerPlayer> players = context.getSource().getServer().getPlayerList().getPlayers();
                for (ServerPlayer player : players) {
                    var speed = player.getAttribute(Attributes.ATTACK_SPEED);
                    if (speed != null) {
                        double original = speed.getBaseValue();
                        speed.setBaseValue(1024);
                        speed.setBaseValue(original);
                    }
                    Fx.tell(player, "\u00a7e\u00a7oAttack cooldowns have been normalized by an admin.");
                }
                return players.size();
            }));
        }

        root.then(fixGems());

        root.then(Commands.literal("oraxen").requires(AdminCommands::isAdmin)
                .executes(context -> {
                    context.getSource().sendSystemMessage(Component.literal(
                            "\u00a77Auto-replace legacy gems on join: "
                            + (Config.getBoolean("oraxen-items.fix-on-join", true)
                            ? "\u00a7aEnabled" : "\u00a7cDisabled") + "\u00a77. Use /bliss oraxen <true|false>."));
                    return 1;
                })
                .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(context -> {
                    boolean on = BoolArgumentType.getBool(context, "enabled");
                    Config.set("oraxen-items.fix-on-join", on);
                    context.getSource().sendSystemMessage(Component.literal(on
                            ? "\u00a7aLegacy gems will now be replaced with current items when players join!"
                            : "\u00a7cAutomatic gem replacement on join has been disabled!"));
                    return 1;
                })));

        root.then(Commands.literal("news").executes(context -> news(context.getSource())));

        root.then(Commands.literal("amplify").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            if (!Gems.WEALTH.has(player)) {
                Fx.tell(player, "\u00a7cYou need a Wealth gem to use Amplification!");
                return 0;
            }
            Gems.WEALTH.use(player, Gems.WEALTH.tier(player), Abilities.Slot.QUATERNARY);
            return 1;
        }));

        root.then(Commands.literal("autosmelt").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            if (!Gems.FIRE.has(player) && !(Gems.WEALTH.has(player) && Gems.WEALTH.tier(player) >= 2)) {
                Fx.tell(player, "\u00a7c\u00a7lYou need the Fire Gem or Wealth Gem (Tier 2) to use auto-smelt!");
                return 0;
            }
            boolean off = !"off".equals(PlayerData.extra(player, "autosmelt"));
            PlayerData.setExtra(player, "autosmelt", off ? "off" : "on");
            Fx.tell(player, off ? "\u00a7c\u00a7lAuto-Smelt disabled!"
                    : "\u00a7a\u00a7lAuto-Smelt enabled! Ores will now be automatically smelted when mined.");
            return 1;
        }));

        root.then(Commands.literal("enchantlimit").requires(AdminCommands::isAdmin)
                .executes(context -> {
                    Config.getStrings("enchant-limiter.limits").forEach((name, level) ->
                            context.getSource().sendSystemMessage(Component.literal("\u00a7e" + name + ": \u00a7f" + level)));
                    return 1;
                })
                .then(Commands.argument("enchantment", StringArgumentType.word())
                        .then(Commands.argument("max", IntegerArgumentType.integer(0, 255)).executes(context -> {
                            String name = StringArgumentType.getString(context, "enchantment");
                            int max = IntegerArgumentType.getInteger(context, "max");
                            Config.set("enchant-limiter.limits." + name, max);
                            context.getSource().sendSystemMessage(Component.literal(
                                    "\u00a7aSet enchantment limit for \u00a7e" + name + "\u00a7a to \u00a7e" + max));
                            return 1;
                        }))));

        root.then(Commands.literal("spawnvillager").requires(AdminCommands::isAdmin)
                .then(Commands.argument("type", StringArgumentType.word())
                        .suggests((context, builder) ->
                                SharedSuggestionProvider.suggest(List.of("mace1", "mace2", "mace3"), builder))
                        .executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            String type = StringArgumentType.getString(context, "type");
                            boolean ok = Merchants.spawn(Fx.level(player), player.position(), type) != null;
                            Fx.tell(player, ok ? "\u00a7aSpawned custom merchant: \u00a7e" + type
                                    : "\u00a7cUnknown villager type. Options: mace1, mace2, mace3");
                            return ok ? 1 : 0;
                        })));
    }

    // ---- news and hearts ----

    private static int news(CommandSourceStack source) {
        for (String line : List.of("",
                "\u00a76\u00a7l================== \u00a7e\u00a7lBLISSGEMS NEWS \u00a76\u00a7l==================", "",
                "\u00a7b\u2726 \u00a73\u00a7lSPAWN BEACON GEM REPAIRS:",
                "  \u00a77\u2022 Status: " + Rites.repairStatus(),
                "  \u00a77\u2022 Coordinates: \u00a7fX: " + (int) Config.getDouble("spawn-beacon.x", 0.5)
                        + ", Y: " + (int) Config.getDouble("spawn-beacon.y", 64)
                        + ", Z: " + (int) Config.getDouble("spawn-beacon.z", 0.5), "",
                "\u00a7d\u2726 \u00a75\u00a7lCOMBAT & WORLD RULES:",
                "  \u00a77\u2022 Ender Pearl Cooldown: \u00a7e" + Config.getInt("combat.ender-pearl-cooldown-seconds", 15) + "s",
                "  \u00a77\u2022 Tempered Mace: \u00a7660s Combat CD",
                "  \u00a77\u2022 Merchants: \u00a7e1 Trade per item per player \u00a77| \u00a7dShift+RClick for Soul Form",
                "", "\u00a76\u00a7l=====================================================")) {
            source.sendSystemMessage(Component.literal(line));
        }
        return 1;
    }

    /**
     * Puts max health back to ten hearts. With ownOnly, only BlissGems' own modifiers are removed.
     * Returns how many were removed.
     */
    static int tenHearts(ServerPlayer player, boolean ownOnly) {
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) {
            return 0;
        }
        int removed = 0;
        for (AttributeModifier modifier : List.copyOf(health.getModifiers())) {
            if (!ownOnly || modifier.id().getNamespace().equals("blissgems")) {
                health.removeModifier(modifier.id());
                removed++;
            }
        }
        health.setBaseValue(20);
        if (player.getHealth() > player.getMaxHealth()) {
            player.setHealth(player.getMaxHealth());
        }
        return removed;
    }

    private static int fixHearts(CommandSourceStack source, ServerPlayer target) {
        int removed = tenHearts(target, false);
        target.setHealth(target.getMaxHealth());
        Fx.tell(target, "\u00a7d\u00a7l\u2764 \u00a7fYour hearts have been restored.");
        source.sendSystemMessage(Component.literal("\u00a7aFixed hearts for " + target.getScoreboardName()
                + " (removed " + removed + " modifier(s))."));
        return 1;
    }

    // ---- legacy items ----

    private static LiteralArgumentBuilder<CommandSourceStack> fixGems() {
        return Commands.literal("fixgems").requires(AdminCommands::isAdmin)
                .executes(context -> fixGems(context.getSource(), context.getSource().getPlayerOrException()))
                .then(Commands.literal("all").executes(context -> {
                    int players = 0;
                    int items = 0;
                    for (ServerPlayer player : context.getSource().getServer().getPlayerList().getPlayers()) {
                        int fixed = GemItems.fix(player);
                        if (fixed > 0) {
                            players++;
                            items += fixed;
                        }
                    }
                    context.getSource().sendSystemMessage(Component.literal("\u00a7aReplaced \u00a7e" + items
                            + "\u00a7a legacy gem item(s) across \u00a7e" + players + "\u00a7a player(s)."));
                    return items;
                }))
                .then(Commands.argument("player", EntityArgument.player()).executes(context ->
                        fixGems(context.getSource(), EntityArgument.getPlayer(context, "player"))));
    }

    private static int fixGems(CommandSourceStack source, ServerPlayer target) {
        int fixed = GemItems.fix(target);
        source.sendSystemMessage(Component.literal(fixed > 0
                ? "\u00a7aReplaced \u00a7e" + fixed + "\u00a7a legacy gem item(s) for \u00a7e"
                        + target.getScoreboardName() + "\u00a7a."
                : "\u00a77No legacy gem items found for \u00a7e" + target.getScoreboardName() + "\u00a77."));
        return fixed;
    }

    /** /news, /fixgems, /fixhearts and /fixedhearts, which the plugin registers as their own commands. */
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : List.of("news", "gemnews")) {
            dispatcher.register(Commands.literal(name).executes(context -> news(context.getSource())));
        }
        dispatcher.register(fixGems());
        dispatcher.register(Commands.literal("fixhearts").requires(AdminCommands::isAdmin)
                .executes(context -> fixHearts(context.getSource(), context.getSource().getPlayerOrException()))
                .then(Commands.argument("player", EntityArgument.player()).executes(context ->
                        fixHearts(context.getSource(), EntityArgument.getPlayer(context, "player")))));
        dispatcher.register(Commands.literal("fixedhearts").requires(AdminCommands::isAdmin)
                .then(Commands.literal("everyone")
                        .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(context -> {
                            boolean on = BoolArgumentType.getBool(context, "enabled");
                            Config.set("fixed-hearts.enabled", on);
                            if (on) {
                                boolean ownOnly = Config.getBoolean("fixed-hearts.respect-external-hearts", true);
                                context.getSource().getServer().getPlayerList().getPlayers()
                                        .forEach(player -> tenHearts(player, ownOnly));
                            }
                            context.getSource().sendSystemMessage(Component.literal(on
                                    ? "\u00a7d\u00a7l\u2764 \u00a7aFixed hearts \u00a7lENABLED\u00a7a. Everyone is locked to "
                                    + "10 hearts on join."
                                    : "\u00a7d\u00a7l\u2764 \u00a7eFixed hearts \u00a7lDISABLED\u00a7e. Players keep their "
                                    + "current hearts on join."));
                            return 1;
                        }))));
        dispatcher.register(Commands.literal("fixedhearts").requires(AdminCommands::isAdmin).executes(context -> {
            context.getSource().sendSystemMessage(Component.literal("\u00a77Usage: /fixedhearts everyone <true|false>. "
                    + "Currently: " + (Config.getBoolean("fixed-hearts.enabled", false)
                    ? "\u00a7aenabled" : "\u00a7cdisabled")));
            return 1;
        }));
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }
}
