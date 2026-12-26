package dev.xoperr.blissgems;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.ItemStack;

final class BlissCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("bliss");

        ability(root, "ability:main", Abilities.Slot.PRIMARY);
        ability(root, "ability:secondary", Abilities.Slot.SECONDARY);
        ability(root, "ability:tertiary", Abilities.Slot.TERTIARY);
        ability(root, "ability:quaternary", Abilities.Slot.QUATERNARY);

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

        trust(root, "trust", true);
        trust(root, "untrust", false);

        LiteralCommandNode<CommandSourceStack> node = dispatcher.register(root);
        dispatcher.register(Commands.literal("bg").redirect(node));
        dispatcher.register(Commands.literal("gems").redirect(node));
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
        // Adds to the inventory, or drops at the player's feet if it is full.
        player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
        return 1;
    }
}
