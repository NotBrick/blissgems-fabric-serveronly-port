package dev.xoperr.blissgems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private final Map<Integer, Runnable> buttons;

    private Menu(int id, Inventory inventory, SimpleContainer contents, Map<Integer, Runnable> buttons) {
        super(MenuType.GENERIC_9x6, id, inventory, contents, 6);
        this.buttons = buttons;
    }

    /** Nothing ever moves: a click only presses a button. */
    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        sendAllDataToRemote();
        Runnable action = buttons.get(slot);
        if (action != null && input == ContainerInput.PICKUP) {
            // Next tick, so a button that opens another screen does not do it mid-click.
            Scheduler.later(1, action);
        }
    }

    private static final class Page {
        final SimpleContainer contents = new SimpleContainer(54);
        final Map<Integer, Runnable> buttons = new HashMap<>();

        void set(int slot, ItemStack icon, Runnable action) {
            contents.setItem(slot, icon);
            if (action != null) {
                buttons.put(slot, action);
            }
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

    private static ItemStack icon(String item, String name, String... lore) {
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

        page.set(11, has
                ? icon("nautilus_shell", "\u00a7d\u00a7lYour Gem", "\u00a77Type: \u00a7f" + name,
                        "\u00a77Tier: \u00a7f" + Gems.tierOf(id))
                : icon("barrier", "\u00a7c\u00a7lNo Gem", "\u00a77You don't have a gem equipped!"), null);
        page.set(13, icon("nether_star", "\u00a7b\u00a7lEnergy Status", "\u00a77Energy: \u00a7f" + energy
                + "\u00a78/\u00a7f10", "", energy == 0 ? "\u00a7c\u2718 Abilities disabled"
                : "\u00a7a\u2714 Abilities enabled", energy == 0 ? "\u00a7c\u2718 Passives disabled"
                : "\u00a7a\u2714 Passives enabled"), null);
        if (isAdmin(player)) {
            page.set(15, icon("tripwire_hook", "\u00a7e\u00a7l\ud83c\udfb0 SPIN FOR NEW GEM",
                    "\u00a77Click to reroll your gem!", "\u00a77Cost: 2 Energy",
                    "\u00a77You get random gem (no repeats)"), () -> spin(player));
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
        Fx.tell(player, "\u00a7a\u00a7l\u2714 GEM REROLLED!");
        Fx.tell(player, "\u00a77New Gem: \u00a7f" + GemItems.displayName(type));
        Fx.tell(player, "\u00a77Energy: \u00a7c" + PlayerData.energy(player) + " \u00a78(-2)");
        Fx.particles(player, "totem_of_undying", 1.0, 50, 0.5, 0.1);
        Fx.particles(player, "enchant", 1.0, 100, 0.8, 0.8);
    }

    // ---- admin ----

    private static void admin(ServerPlayer player) {
        Page page = new Page();
        page.set(16, icon("echo_shard", "\u00a7d\u00a7lGem Operations", "\u00a77Give yourself gems and items"),
                () -> gems(player));
        page.set(19, icon("nether_star", "\u00a7b\u00a7lEnergy Control", "\u00a77Change your energy"),
                () -> energy(player));
        page.set(21, icon("clock", "\u00a7a\u00a7lReload Config"), () -> command(player, "bliss reload"));
        page.set(31, icon("player_head", "\u00a7e\u00a7lPlayer Menu"), () -> main(player));
        page.open(player, "BlissGems Admin");
    }

    private static void gems(ServerPlayer player) {
        Page page = new Page();
        String[] types = {"astra", "fire", "flux", "life", "puff", "speed", "strength", "wealth"};
        for (int tier = 1; tier <= 2; tier++) {
            for (int i = 0; i < types.length; i++) {
                give(page, player, (tier - 1) * 9 + i, types[i] + "_gem_t" + tier);
            }
        }
        String[] items = {"energy_bottle", "gem_trader", "gem_upgrader", "gem_fragment"};
        for (int i = 0; i < items.length; i++) {
            give(page, player, 27 + i, items[i]);
        }
        page.set(49, icon("arrow", "\u00a7eBack"), () -> admin(player));
        page.open(player, "Gem Operations");
    }

    private static void give(Page page, ServerPlayer player, int slot, String id) {
        page.set(slot, GemItems.create(id, 10), () -> command(player,
                "bliss give " + player.getScoreboardName() + " " + id));
    }

    private static void energy(ServerPlayer player) {
        Page page = new Page();
        int max = Config.getInt("energy.max-energy", 10);
        page.set(20, icon("red_dye", "\u00a7c-1 Energy"), () -> set(player, PlayerData.energy(player) - 1));
        page.set(22, icon("nether_star", "\u00a7bEnergy: " + PlayerData.energy(player)), null);
        page.set(24, icon("lime_dye", "\u00a7a+1 Energy"), () -> set(player, PlayerData.energy(player) + 1));
        page.set(31, icon("experience_bottle", "\u00a7aMax Energy"), () -> set(player, max));
        page.set(49, icon("arrow", "\u00a7eBack"), () -> admin(player));
        page.open(player, "Energy Control");
    }

    private static void set(ServerPlayer player, int value) {
        PlayerData.setEnergy(player, value);
        energy(player);
    }
}
