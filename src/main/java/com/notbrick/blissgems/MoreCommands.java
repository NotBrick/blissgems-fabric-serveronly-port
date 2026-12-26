package com.notbrick.blissgems;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;

/** stats, achievements, trusted, whoowns, reroll, giveitem, transfer, clearcds, nocdtoggle. */
final class MoreCommands {
    private static final List<String> ITEMS = List.of("energy_bottle", "gem_trader", "gem_fragment",
            "gem_upgrader", "repair_kit", "revive_beacon", "restoration_book", "prismatic_edge");
    private static final Set<String> TRANSFERABLE =
            Set.of("gem_trader", "gem_upgrader", "energy_bottle", "repair_kit");
    private static final String RULE = "\u00a76\u00a7m" + "\u2550".repeat(40);

    static void add(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.executes(context -> {
            ServerPlayer player = context.getSource().getPlayer();
            if (player != null) {
                return Menu.open(player);
            }
            reply(context, "/bliss give|giveitem|energy|reroll|reload|smp|bannable|clearcds|enchantlimit|setwatts|news");
            return 1;
        });
        for (String name : List.of("menu", "gui", "viewer", "gemviewer")) {
            root.then(Commands.literal(name)
                    .executes(context -> Menu.open(context.getSource().getPlayerOrException())));
        }
        root.then(Commands.literal("pockets").executes(context -> {
            Gems.WEALTH.pockets(context.getSource().getPlayerOrException());
            return 1;
        }));
        AdminCommands.add(root);
        var ability = Commands.literal("ability");
        for (Abilities.Slot each : Abilities.Slot.values()) {
            slot(ability, each.name().toLowerCase(Locale.ROOT), each);
        }
        slot(ability, "main", Abilities.Slot.PRIMARY);
        root.then(ability);
        slot(root, "primary", Abilities.Slot.PRIMARY);
        slot(root, "main", Abilities.Slot.PRIMARY);
        slot(root, "secondary", Abilities.Slot.SECONDARY);
        slot(root, "tertiary", Abilities.Slot.TERTIARY);
        slot(root, "quaternary", Abilities.Slot.QUATERNARY);

        root.then(Commands.literal("stats").executes(context -> top(context.getSource().getPlayerOrException()))
                .then(Commands.literal("top").executes(context -> top(context.getSource().getPlayerOrException())))
                .then(Commands.literal("me").executes(context -> mine(context.getSource().getPlayerOrException())))
                .then(Commands.literal("my").executes(context -> mine(context.getSource().getPlayerOrException())))
                .then(Commands.literal("personal").executes(context -> mine(context.getSource().getPlayerOrException())))
                .then(Commands.literal("usage").executes(context -> usage(context.getSource().getPlayerOrException())))
                .then(Commands.literal("gems").executes(context -> usage(context.getSource().getPlayerOrException()))));
        root.then(Commands.literal("achievements")
                .executes(context -> achievements(context.getSource().getPlayerOrException())));
        root.then(Commands.literal("trusted")
                .executes(context -> trusted(context.getSource().getPlayerOrException())));
        root.then(Commands.literal("whoowns").requires(MoreCommands::isAdmin)
                .executes(context -> whoOwns(context.getSource().getPlayerOrException())));

        root.then(Commands.literal("reroll").requires(MoreCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(context -> reroll(context, 1))
                        .then(Commands.argument("tier", IntegerArgumentType.integer(1, 2))
                                .executes(context -> reroll(context, IntegerArgumentType.getInteger(context, "tier"))))));

        root.then(Commands.literal("giveitem").requires(MoreCommands::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("item", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(ITEMS, builder))
                                .executes(context -> giveItem(context, 1))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                        .executes(context -> giveItem(context,
                                                IntegerArgumentType.getInteger(context, "amount")))))));

        root.then(Commands.literal("transfer")
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("item", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(TRANSFERABLE, builder))
                                .executes(context -> transfer(context, 1))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                        .executes(context -> transfer(context,
                                                IntegerArgumentType.getInteger(context, "amount")))))));

        root.then(Commands.literal("clearcds").requires(MoreCommands::isAdmin)
                .then(Commands.literal("all").executes(context -> {
                    List<ServerPlayer> players = context.getSource().getServer().getPlayerList().getPlayers();
                    players.forEach(Abilities::clearCooldowns);
                    reply(context, "\u00a7a\u00a7lCleared all ability cooldowns for " + players.size() + " player(s)!");
                    return players.size();
                }))
                .then(Commands.argument("player", EntityArgument.player()).executes(context -> {
                    ServerPlayer target = EntityArgument.getPlayer(context, "player");
                    Abilities.clearCooldowns(target);
                    reply(context, "\u00a7aCleared cooldowns for " + target.getScoreboardName());
                    return 1;
                })));

        root.then(Commands.literal("nocdtoggle").requires(MoreCommands::isAdmin)
                .executes(context -> noCooldown(context, context.getSource().getPlayerOrException()))
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(context -> noCooldown(context, EntityArgument.getPlayer(context, "player")))));
    }

    private static boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static void reply(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendSystemMessage(Component.literal(message));
    }

    private static void slot(LiteralArgumentBuilder<CommandSourceStack> root, String name, Abilities.Slot slot) {
        root.then(Commands.literal(name).executes(context -> {
            Abilities.use(context.getSource().getPlayerOrException(), slot);
            return 1;
        }));
    }

    private static int noCooldown(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        boolean off = Abilities.toggleNoCooldown(target);
        reply(context, "\u00a7aCooldowns " + (off ? "disabled" : "enabled") + " for " + target.getScoreboardName());
        return 1;
    }

    // ---- stats ----

    private static void header(ServerPlayer player, String title) {
        Fx.tell(player, RULE);
        Fx.tell(player, "\u00a7e\u00a7l" + title);
        Fx.tell(player, RULE);
    }

    private static int top(ServerPlayer player) {
        header(player, "\ud83c\udfc6 TOP KILLERS \ud83c\udfc6");
        List<Map.Entry<UUID, Integer>> top = new ArrayList<>(PlayerData.kills().entrySet());
        top.sort(Map.Entry.<UUID, Integer>comparingByValue(Comparator.reverseOrder()));
        if (top.isEmpty()) {
            Fx.tell(player, "\u00a77No kills recorded yet.");
        }
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            String medal = i == 0 ? "\ud83e\udd47" : i == 1 ? "\ud83e\udd48" : i == 2 ? "\ud83e\udd49" : "  ";
            Fx.tell(player, "\u00a7e" + medal + " \u00a77#" + (i + 1) + " \u00a7f" + PlayerData.name(top.get(i).getKey())
                    + " \u00a77- \u00a7f" + top.get(i).getValue() + " \u00a77kills");
        }
        Fx.tell(player, RULE);
        Fx.tell(player, "\u00a78Use \u00a77/bliss stats me \u00a78for your personal stats");
        Fx.tell(player, "\u00a78Use \u00a77/bliss stats gems \u00a78for gem distribution");
        return 1;
    }

    private static int mine(ServerPlayer player) {
        header(player, "\ud83d\udcca YOUR STATS \ud83d\udcca");
        int kills = PlayerData.killCount(player);
        int deaths = PlayerData.deathCount(player);
        String gem = GemItems.activeGem(player);
        Fx.tell(player, "\u00a77Kills: \u00a7f" + kills);
        Fx.tell(player, "\u00a77Deaths: \u00a7f" + deaths);
        Fx.tell(player, "\u00a77K/D Ratio: \u00a7f"
                + (deaths == 0 ? Integer.toString(kills) : String.format(Locale.ROOT, "%.2f", (double) kills / deaths)));
        Fx.tell(player, "\u00a77Time Played: \u00a7f" + time(Progress.playTime(player)));
        Fx.tell(player, "\u00a77Current Gem: \u00a7f"
                + (gem.isEmpty() ? "None" : GemItems.displayName(GemItems.type(gem))));
        Fx.tell(player, "\u00a77Energy: \u00a7f" + PlayerData.energy(player) + "\u00a78/\u00a7f10");
        Fx.tell(player, RULE);
        return 1;
    }

    private static String time(long milliseconds) {
        long seconds = milliseconds / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;
        if (days > 0) {
            return days + "d " + hours % 24 + "h";
        }
        if (hours > 0) {
            return hours + "h " + minutes % 60 + "m";
        }
        return minutes > 0 ? minutes + "m " + seconds % 60 + "s" : seconds + "s";
    }

    private static int usage(ServerPlayer player) {
        header(player, "\ud83d\udc8e GEM DISTRIBUTION \ud83d\udc8e");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ServerPlayer online : Fx.level(player).getServer().getPlayerList().getPlayers()) {
            String gem = GemItems.activeGem(online);
            counts.merge(gem.isEmpty() ? "None" : GemItems.displayName(GemItems.type(gem)), 1, Integer::sum);
        }
        counts.forEach((gem, count) -> Fx.tell(player,
                "\u00a77" + gem + ": \u00a7f" + count + " \u00a77player" + (count == 1 ? "" : "s")));
        Fx.tell(player, RULE);
        return 1;
    }

    private static int achievements(ServerPlayer player) {
        Set<String> unlocked = PlayerData.unlocked(player);
        Fx.tell(player, "\u00a76\u00a7l\u2b50 Achievements (" + unlocked.size() + "/" + Achievement.values().length + ")");
        for (Achievement achievement : Achievement.values()) {
            String text = achievement.title + " \u00a77- " + achievement.description;
            if (unlocked.contains(achievement.name())) {
                Fx.tell(player, "\u00a7a\u2714 \u00a7e" + text);
                continue;
            }
            int progress = Progress.progress(player, achievement);
            Fx.tell(player, "\u00a78\u2718 \u00a77" + text + (achievement.target > 1 && progress > 0
                    ? " \u00a7e(" + progress + "/" + achievement.target + ")" : ""));
        }
        return 1;
    }

    // ---- players and items ----

    private static int trusted(ServerPlayer player) {
        Set<UUID> trusted = PlayerData.trusted(player);
        if (trusted.isEmpty()) {
            Fx.tell(player, "\u00a77You have no trusted players. Use \u00a7b/bliss trust <player>\u00a77 to add someone.");
            return 0;
        }
        Fx.tell(player, "\u00a75\u00a7lTrusted Players (" + trusted.size() + "):");
        for (UUID id : trusted) {
            boolean online = Fx.level(player).getServer().getPlayerList().getPlayer(id) != null;
            Fx.tell(player, "\u00a78 - \u00a7b" + PlayerData.name(id) + (online ? " \u00a7a[Online]" : " \u00a77[Offline]"));
        }
        return trusted.size();
    }

    private static int whoOwns(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            Fx.tell(player, "\u00a7cHold an item in your main hand.");
            return 0;
        }
        UUID owner = Ownership.owner(held);
        if (owner == null) {
            Fx.tell(player, "\u00a7eThat item has no ownership stamp.");
            return 0;
        }
        Fx.tell(player, "\u00a7d\u00a7lOwner: \u00a7f" + Ownership.ownerName(held) + " \u00a77(" + owner + ")");
        return 1;
    }

    private static int reroll(CommandContext<CommandSourceStack> context, int tier) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        List<String> types = Lifecycle.enabledGems();
        if (types.isEmpty()) {
            reply(context, "\u00a7cNo gems are enabled in the config!");
            return 0;
        }
        String type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        ItemStack gem = GemItems.create(type + "_gem_t" + tier, PlayerData.energy(target));
        if (gem.isEmpty()) {
            reply(context, "\u00a7cFailed to reroll gem!");
            return 0;
        }
        for (int i = 0; i < target.getInventory().getContainerSize(); i++) {
            if (Protection.isGemStack(target.getInventory().getItem(i))) {
                target.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
        reply(context, "\u00a7d\u00a7lInitiating gem ritual for " + target.getScoreboardName() + "...");
        Fx.tell(target, "\u00a7d\u00a7l\u00a7nGEM REROLL RITUAL");
        Fx.tell(target, "\u00a77\u00a7oThe ancient powers are choosing your fate...");
        Rituals.gem(target, type, tier);
        Progress.unlock(target, Achievement.REAWAKENING);
        var server = context.getSource().getServer();
        UUID id = target.getUUID();
        String name = GemItems.displayName(type);
        Scheduler.later(20, () -> {
            ServerPlayer now = server.getPlayerList().getPlayer(id);
            if (now == null) {
                PlayerData.stashGems(target, new ArrayList<>(List.of(type + "_gem_t" + tier)));
                return;
            }
            ItemStack fresh = GemItems.create(type + "_gem_t" + tier, PlayerData.energy(now));
            if (now.getOffhandItem().isEmpty()) {
                now.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, fresh);
            } else {
                Items.give(now, fresh);
            }
            Fx.tell(now, "\u00a7d\u00a7l\u00bb \u00a7fYour gem has been chosen: \u00a7l" + name + " \u00a7f(Tier " + tier
                    + ")\u00a7d\u00a7l \u00ab");
        });
        reply(context, "\u00a7aRerolled " + target.getScoreboardName() + "'s gem to " + name + " (Tier " + tier + ")!");
        return 1;
    }

    private static int giveItem(CommandContext<CommandSourceStack> context, int amount) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        String id = StringArgumentType.getString(context, "item").toLowerCase(Locale.ROOT);
        if (!ITEMS.contains(id) || GemItems.create(id, 0).isEmpty()) {
            reply(context, "\u00a7cAvailable items: " + String.join(", ", ITEMS));
            return 0;
        }
        // One at a time: some of these do not stack.
        for (int i = 0; i < amount; i++) {
            Items.give(target, GemItems.create(id, 0));
        }
        reply(context, "\u00a7aGave " + amount + "x " + id + " to " + target.getScoreboardName() + "!");
        Fx.tell(target, "\u00a7aYou received " + amount + "x " + id + "!");
        return amount;
    }

    /** Moves the real stacks, so upgrader charges are kept. */
    private static int transfer(CommandContext<CommandSourceStack> context, int amount) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        String id = StringArgumentType.getString(context, "item").toLowerCase(Locale.ROOT);
        if (player == target) {
            Fx.tell(player, "\u00a7cYou can't transfer items to yourself!");
            return 0;
        }
        if (!TRANSFERABLE.contains(id)) {
            Fx.tell(player, "\u00a7cYou can only transfer: \u00a7f" + String.join(", ", TRANSFERABLE));
            return 0;
        }
        var inventory = player.getInventory();
        int have = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (GemItems.idOf(inventory.getItem(i)).equals(id)) {
                have += inventory.getItem(i).getCount();
            }
        }
        if (have < amount) {
            Fx.tell(player, "\u00a7cYou only have \u00a7f" + have + "\u00a7c of that item.");
            return 0;
        }
        int left = amount;
        for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
            ItemStack stack = inventory.getItem(i);
            if (!GemItems.idOf(stack).equals(id)) {
                continue;
            }
            int moving = Math.min(left, stack.getCount());
            ItemStack part = stack.copyWithCount(moving);
            target.getInventory().add(part);
            int moved = moving - part.getCount();
            stack.shrink(moved);
            left -= moved;
            if (moved < moving) {
                break;
            }
        }
        int delivered = amount - left;
        if (delivered == 0) {
            Fx.tell(player, "\u00a7c" + target.getScoreboardName() + "'s inventory is full, nothing was transferred.");
            return 0;
        }
        Fx.tell(player, "\u00a7aTransferred \u00a7f" + delivered + "x " + id + " \u00a7ato "
                + target.getScoreboardName() + "!");
        Fx.tell(target, "\u00a7a" + player.getScoreboardName() + " transferred you \u00a7f" + delivered + "x " + id);
        return delivered;
    }
}
