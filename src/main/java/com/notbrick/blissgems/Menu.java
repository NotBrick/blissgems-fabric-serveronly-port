package com.notbrick.blissgems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/** The /bliss menus, as ordinary chest screens so vanilla clients can use them. */
final class Menu extends ChestMenu {
    private static final String[] TYPES = {"astra", "fire", "flux", "life", "puff", "speed", "strength", "wealth"};

    /** What a button does, given how it was clicked. */
    private interface Click {
        void run(boolean right, boolean shift);
    }

    private final Map<Integer, Click> buttons;

    private Menu(int id, Inventory inventory, SimpleContainer contents, Map<Integer, Click> buttons) {
        super(MenuType.GENERIC_9x6, id, inventory, contents, 6);
        this.buttons = buttons;
    }

    /** Nothing ever moves: a click only presses a button. */
    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        sendAllDataToRemote();
        Click action = buttons.get(slot);
        boolean shift = input == ContainerInput.QUICK_MOVE;
        if (action != null && (shift || input == ContainerInput.PICKUP) && player instanceof ServerPlayer clicker) {
            // Next tick, so a button that opens another screen does not do it mid-click.
            Scheduler.later(1, () -> {
                Fx.soundTo(clicker, "ui.button.click", 0.5, 1.0);
                action.run(button == 1, shift);
            });
        }
    }

    private static final class Page {
        final SimpleContainer contents = new SimpleContainer(54);
        final Map<Integer, Click> buttons = new HashMap<>();

        void set(int slot, ItemStack icon, Runnable action) {
            click(slot, icon, action == null ? null : (right, shift) -> action.run());
        }

        void click(int slot, ItemStack icon, Click action) {
            contents.setItem(slot, icon);
            if (action != null) {
                buttons.put(slot, action);
            }
        }

        /** An admin button: the permission is checked again when it is pressed. */
        void admin(int slot, ItemStack icon, ServerPlayer player, Click action) {
            click(slot, icon, (right, shift) -> {
                if (isAdmin(player)) {
                    action.run(right, shift);
                } else {
                    player.closeContainer();
                }
            });
        }

        void open(ServerPlayer player, String title) {
            player.openMenu(new SimpleMenuProvider(
                    (id, inventory, viewer) -> new Menu(id, inventory, contents, buttons), Component.literal(title)));
        }
    }

    private static boolean isAdmin(ServerPlayer player) {
        return player.createCommandSourceStack().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static Component line(String text) {
        return Text.legacy(text, null).withStyle(style -> style.withItalic(false));
    }

    static ItemStack icon(String item, String name, String... lore) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(item)));
        stack.set(DataComponents.CUSTOM_NAME, line(name));
        List<Component> lines = new ArrayList<>();
        for (String text : lore) {
            lines.add(line(text));
        }
        stack.set(DataComponents.LORE, new ItemLore(lines));
        return stack;
    }

    private static void command(ServerPlayer player, String command) {
        player.closeContainer();
        Fx.level(player).getServer().getCommands()
                .performPrefixedCommand(player.createCommandSourceStack(), command);
    }

    static int open(ServerPlayer player) {
        if (isAdmin(player)) {
            admin(player);
        } else {
            main(player);
        }
        return 1;
    }

    private static void main(ServerPlayer player) {
        Page page = new Page();
        String id = GemItems.activeGem(player);
        boolean has = !id.isEmpty();
        String name = has ? GemItems.displayName(GemItems.type(id)) : "";
        int energy = PlayerData.energy(player);

        List<String> gem = new ArrayList<>();
        if (has) {
            gem.add("\u00a77Type: \u00a7f" + name);
            gem.add("\u00a77Tier: \u00a7f" + Gems.tierOf(id));
            gem.add("");
            gem.add("\u00a77Description:");
            gem.add("\u00a78" + description(GemItems.type(id)));
        } else {
            gem.add("\u00a77You don't have a gem equipped!");
        }
        page.set(11, icon(has ? "echo_shard" : "barrier", has ? "\u00a7d\u00a7lYour Gem" : "\u00a7c\u00a7lNo Gem",
                gem.toArray(String[]::new)), null);
        int max = Config.getInt("energy.max-energy", 10);
        StringBuilder bar = new StringBuilder("\u00a78[");
        for (int i = 0; i < max; i++) {
            bar.append(i < energy ? "\u00a7a\u25a0" : "\u00a77\u25a0");
        }
        page.set(13, icon("nether_star", "\u00a7b\u00a7lEnergy Status",
                "\u00a77Energy: \u00a7f" + energy + "\u00a78/\u00a7f" + max,
                "\u00a77State: \u00a7f" + BlissCommands.stateName(energy), "", bar.append("\u00a78]").toString(), "",
                energy == 0 ? "\u00a7c\u2718 Abilities disabled" : "\u00a7a\u2714 Abilities enabled",
                energy <= 1 ? "\u00a7c\u2718 Passives disabled" : "\u00a7a\u2714 Passives enabled"), null);
        if (isAdmin(player)) {
            page.set(15, icon("tripwire_hook", "\u00a7e\u00a7l\ud83c\udfb0 SPIN FOR NEW GEM",
                    "\u00a77Click to reroll your gem!", "\u00a77Cost: 2 Energy",
                    "\u00a77You get random gem (no repeats)"), () -> {
                        if (isAdmin(player)) {
                            spin(player);
                        }
                    });
        }
        page.set(20, icon("blaze_rod", "\u00a7c\u00a7lAbilities", has ? "\u00a77Gem: \u00a7f" + name
                : "\u00a77No gem equipped", "\u00a78Click for details"), () -> command(player, "bliss ability"));
        page.set(22, icon("amethyst_shard", "\u00a76\u00a7lPassive Effects",
                has ? "\u00a77Gem: \u00a7f" + name : "\u00a77No passives",
                has && energy > 0 ? "\u00a77Status: \u00a7aActive" : "\u00a77Status: \u00a7cInactive"), null);
        page.set(24, icon("repeater", "\u00a73\u00a7lCooldowns", "\u00a77Track your ability",
                "\u00a77cooldown timers", "\u00a78Click for details"), () -> {
                    player.closeContainer();
                    Fx.tell(player, "\u00a73\u00a7l\u23f1 COOLDOWNS \u00a7r\u00a77- Hold your gem to see "
                            + "cooldowns in action bar!");
                });
        page.set(29, icon("emerald", "\u00a72\u00a7lTrusted Players", "\u00a77Count: \u00a7f"
                + PlayerData.trusted(player).size(), "\u00a78Use /bliss trust <player>"),
                () -> command(player, "bliss trusted"));
        page.set(31, icon("golden_apple", "\u00a76\u00a7lYour Stats", "\u00a77Kills: \u00a7f"
                + PlayerData.killCount(player), "\u00a78Type /bliss stats"), () -> command(player, "bliss stats me"));
        page.set(33, icon("comparator", "\u00a7e\u00a7lSettings", "\u00a77Click Activation: "
                + (PlayerData.clickActivation(player) ? "\u00a7aEnabled" : "\u00a7cDisabled"),
                "\u00a78Click to toggle"), () -> {
                    command(player, "bliss toggle_click");
                    main(player);
                });
        page.set(40, icon("totem_of_undying", "\u00a7e\u00a7lAchievements", "\u00a78Click to view"),
                () -> command(player, "bliss achievements"));
        page.open(player, "BlissGems");
    }

    private static void spin(ServerPlayer player) {
        String id = GemItems.activeGem(player);
        if (PlayerData.energy(player) < 2) {
            Fx.tell(player, "\u00a7c\u00a7lInsufficient Energy! \u00a77You need \u00a7c2 energy \u00a77to reroll.");
            return;
        }
        List<String> types = Lifecycle.enabledGems();
        if (!id.isEmpty()) {
            types.remove(GemItems.type(id));
        }
        if (id.isEmpty() || types.isEmpty()) {
            Fx.tell(player, "\u00a7c\u00a7lNo gem found! \u00a77You need a gem to reroll.");
            return;
        }
        String type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        if (!GemItems.replace(player, type + "_gem_t" + Gems.tierOf(id))) {
            return;
        }
        PlayerData.addEnergy(player, -2);
        player.closeContainer();
        Fx.soundTo(player, "entity.player.levelup", 1.0, 1.5);
        Fx.soundTo(player, "block.enchantment_table.use", 1.0, 1.2);
        Fx.tell(player, "\u00a7a\u00a7l\u2714 GEM REROLLED!");
        Fx.tell(player, "\u00a77New Gem: \u00a7f" + GemItems.displayName(type));
        Fx.tell(player, "\u00a77Energy: \u00a7c" + PlayerData.energy(player) + " \u00a78(-2)");
        Fx.particles(player, "totem_of_undying", 1.0, 50, 0.5, 0.1);
        Fx.particles(player, "enchant", 1.0, 100, 0.8, 0.8);
    }

    private static String description(String type) {
        return switch (type) {
            case "astra" -> "Wield phantom daggers and explore astral dimensions";
            case "fire" -> "Burn your enemies with charged fireballs and cozy campfires";
            case "flux" -> "Stun enemies and unleash electric power";
            case "life" -> "Heal yourself and drain the life from enemies";
            case "puff" -> "Defy gravity with double jumps and immunity to fall damage";
            case "speed" -> "Move faster and sedate your foes";
            case "strength" -> "Empower your strikes and hunt your enemies";
            case "wealth" -> "Find fortune and fuel an empire";
            default -> "";
        };
    }

    // ---- admin ----

    private static void admin(ServerPlayer player) {
        Page page = new Page();
        page.admin(10, icon("player_head", "\u00a7a\u00a7l[Admin] Players", "\u00a77Manage player gems & energy",
                "\u00a77(Click for player list)"), player, (right, shift) -> players(player));
        page.admin(12, icon("diamond", "\u00a79\u00a7l[Admin] Enabled Gems", "\u00a77Toggle gems on/off",
                "\u00a77(Click to see status)"), player, (right, shift) -> enabled(player));
        page.admin(14, icon("repeating_command_block", "\u00a76\u00a7l[Admin] Settings",
                "\u00a77Max Energy: " + Config.getInt("energy.max-energy", 10),
                "\u00a77Starting Energy: " + Config.getInt("energy.starting-energy", 5),
                "\u00a77(Click to view)"), player, (right, shift) -> settings(player));
        page.admin(16, icon("shulker_box", "\u00a7d\u00a7l[Admin] Gem Ops", "\u00a77Give gems and items"),
                player, (right, shift) -> gems(player));
        page.admin(19, icon("redstone_block", "\u00a7c\u00a7l[Admin] Energy Control",
                "\u00a77Change every online player's energy"), player, (right, shift) -> energy(player));
        page.admin(21, icon("lever", "\u00a7b\u00a7l[Admin] Reload Config", "\u00a77Reload config.yml",
                "\u00a77All changes apply"), player, (right, shift) -> command(player, "bliss reload"));
        page.admin(23, icon("writable_book", "\u00a7e\u00a7l[Admin] Config Editor", "\u00a77Edit config values",
                "\u00a77in-game!", "\u00a7aClick to open editor"), player, (right, shift) -> editor(player, 0));
        page.set(31, icon("golden_apple", "\u00a7e\u00a7lPlayer Menu"), () -> main(player));
        page.open(player, "[ADMIN] BlissGems Control");
    }

    private static void back(Page page, ServerPlayer player) {
        page.set(49, icon("barrier", "\u00a7c\u00ab Back", "\u00a77Return to main menu"), () -> admin(player));
    }

    private static List<ServerPlayer> online(ServerPlayer player) {
        return Fx.level(player).getServer().getPlayerList().getPlayers();
    }

    private static void players(ServerPlayer player) {
        Page page = new Page();
        List<ServerPlayer> all = online(player);
        for (int i = 0; i < Math.min(45, all.size()); i++) {
            ServerPlayer target = all.get(i);
            String gem = GemItems.activeGem(target);
            String name = target.getScoreboardName();
            page.admin(i, icon("player_head", "\u00a7e" + name,
                    "\u00a77Gem: \u00a7f" + (gem.isEmpty() ? "None" : GemItems.displayName(GemItems.type(gem))),
                    "\u00a77Energy: \u00a7f" + PlayerData.energy(target) + "\u00a78/\u00a7f"
                            + Config.getInt("energy.max-energy", 10),
                    "", "\u00a7eClick: Manage player"), player, (right, shift) -> {
                        player.closeContainer();
                        Fx.tell(player, "\u00a7a\u00a7l\u00bb Managing: \u00a7f" + name);
                        Fx.tell(player, "\u00a77Use commands:");
                        Fx.tell(player, "\u00a7e/bliss give " + name + " <gem> [tier]");
                        Fx.tell(player, "\u00a7e/bliss energy " + name + " set <amount>");
                    });
        }
        back(page, player);
        page.open(player, "[ADMIN] Player Management");
    }

    private static void enabled(ServerPlayer player) {
        Page page = new Page();
        for (int i = 0; i < TYPES.length; i++) {
            String type = TYPES[i];
            boolean on = Config.getStrings("gems.enabled").getOrDefault(type, "true").equals("true");
            page.admin(i < 7 ? 10 + i : 19, icon(on ? "lime_dye" : "gray_dye",
                    (on ? "\u00a7a" : "\u00a77") + GemItems.displayName(type),
                    "\u00a77Status: " + (on ? "\u00a7aEnabled" : "\u00a7cDisabled"), "", "\u00a7eClick to toggle!"),
                    player, (right, shift) -> {
                        Config.set("gems.enabled." + type, !on);
                        Fx.tell(player, "\u00a7e" + GemItems.displayName(type) + " \u00a77is now "
                                + (!on ? "\u00a7aEnabled" : "\u00a7cDisabled"));
                        enabled(player);
                    });
        }
        back(page, player);
        page.open(player, "[ADMIN] Enabled Gems");
    }

    private static void settings(ServerPlayer player) {
        Page page = new Page();
        setting(page, 11, "Max Energy", "energy.max-energy", "Maximum energy capacity");
        setting(page, 13, "Starting Energy", "energy.starting-energy", "Energy for new gems");
        setting(page, 15, "Gain on Kill", "energy.gain-on-kill", "Energy gained per kill");
        setting(page, 20, "Loss on Death", "energy.loss-on-death", "Energy lost on death");
        back(page, player);
        page.open(player, "[ADMIN] Settings");
    }

    private static void setting(Page page, int slot, String name, String path, String description) {
        page.set(slot, icon("comparator", "\u00a76" + name, "\u00a77Current: \u00a7f" + Config.getInt(path, 0),
                "\u00a77" + description, "", "\u00a78(Read-only - use Config Editor)"), null);
    }

    /** Energy values and every cooldown, 36 to a page. */
    private static void editor(ServerPlayer player, int number) {
        List<String> paths = new ArrayList<>(List.of("energy.max-energy", "energy.starting-energy",
                "energy.gain-on-kill", "energy.loss-on-death"));
        for (String key : Config.getStrings("abilities.cooldowns").keySet()) {
            paths.add("abilities.cooldowns." + key);
        }
        Page page = new Page();
        for (int i = number * 36; i < Math.min(paths.size(), number * 36 + 36); i++) {
            String path = paths.get(i);
            int value = Config.getInt(path, 0);
            page.admin(i - number * 36, icon("paper", "\u00a7e" + path.substring(path.lastIndexOf('.') + 1),
                    "\u00a77Current: \u00a7f" + value, "\u00a77Path: \u00a78" + path, "",
                    "\u00a7aLeft-Click: \u00a77+1", "\u00a7aShift Left-Click: \u00a77+10",
                    "\u00a7cRight-Click: \u00a77-1", "\u00a7cShift Right-Click: \u00a77-10"),
                    player, (right, shift) -> {
                        int change = (right ? -1 : 1) * (shift ? 10 : 1);
                        int next = Math.max(0, value + change);
                        Config.set(path, next);
                        Fx.tell(player, "\u00a7e\u00a7l\u2699 \u00a77" + path + ": \u00a7f" + value
                                + " \u00a77\u2192 \u00a7f" + next);
                        editor(player, number);
                    });
        }
        if (number > 0) {
            page.admin(45, icon("arrow", "\u00a7ePrevious page"), player, (right, shift) -> editor(player, number - 1));
        }
        if ((number + 1) * 36 < paths.size()) {
            page.admin(53, icon("arrow", "\u00a7eNext page"), player, (right, shift) -> editor(player, number + 1));
        }
        back(page, player);
        page.open(player, "[ADMIN] Config Editor");
    }

    private static void gems(ServerPlayer player) {
        Page page = new Page();
        for (int tier = 1; tier <= 2; tier++) {
            for (int i = 0; i < TYPES.length; i++) {
                String id = TYPES[i] + "_gem_t" + tier;
                page.admin((tier - 1) * 9 + i, GemItems.create(id, 10), player, (right, shift) -> command(player,
                        "bliss give " + player.getScoreboardName() + " " + id));
            }
        }
        String[] items = {"energy_bottle", "repair_kit", "gem_upgrader", "gem_trader", "gem_fragment",
                "revive_beacon", "restoration_book", "prismatic_edge"};
        for (int i = 0; i < items.length; i++) {
            item(page, player, 27 + i, items[i]);
        }
        page.set(40, icon("oak_sign", "\u00a77Items", "\u00a7eLeft-click: Give to yourself",
                "\u00a7eRight-click: Give to all online"), null);
        back(page, player);
        page.open(player, "[ADMIN] Gem Operations");
    }

    private static void item(Page page, ServerPlayer player, int slot, String id) {
        ItemStack shown = GemItems.create(id, 0);
        if (shown.isEmpty()) {
            return;
        }
        page.admin(slot, shown, player, (right, shift) -> {
            List<ServerPlayer> targets = right ? online(player) : List.of(player);
            for (ServerPlayer target : targets) {
                Items.give(target, GemItems.create(id, 0));
                Fx.tell(target, "\u00a7a\u00a7l\u2714 Received " + id + "!");
                Fx.soundTo(target, "entity.item.pickup", 1.0, 1.5);
            }
            if (right) {
                Fx.tell(player, "\u00a7a\u00a7l\u2714 Gave " + id + " to " + targets.size() + " players!");
            }
        });
    }

    private static void energy(ServerPlayer player) {
        Page page = new Page();
        int max = Config.getInt("energy.max-energy", 10);
        all(page, player, 11, "Set All to " + max, "\u00a7aSet everyone to max energy", energy -> max);
        all(page, player, 13, "Set All to " + max / 2, "\u00a7eSet everyone to half energy", energy -> max / 2);
        all(page, player, 15, "Add 1 to All", "\u00a7bGive everyone +1 energy", energy -> Math.min(max, energy + 1));
        all(page, player, 20, "Remove 1 from All", "\u00a7cTake -1 energy from everyone",
                energy -> Math.max(0, energy - 1));
        back(page, player);
        page.open(player, "[ADMIN] Energy Control");
    }

    private static void all(Page page, ServerPlayer player, int slot, String name, String description,
                            IntUnaryOperator change) {
        page.admin(slot, icon("redstone", "\u00a7c" + name, description, "", "\u00a7eClick to execute!"), player,
                (right, shift) -> {
                    List<ServerPlayer> targets = online(player);
                    for (ServerPlayer target : targets) {
                        PlayerData.setEnergy(target, change.applyAsInt(PlayerData.energy(target)));
                        Fx.tell(target, "\u00a7c\u00a7l\u26a1 Energy updated by admin!");
                    }
                    Fx.soundTo(player, "block.beacon.power_select", 1.0, 1.5);
                    Fx.tell(player, "\u00a77" + name + " \u00a78(\u00a7f" + targets.size() + " \u00a77players)");
                });
    }
}
