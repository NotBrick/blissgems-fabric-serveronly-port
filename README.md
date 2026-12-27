# 💎 BlissGems for Fabric

**The BlissGems Paper plugin, rebuilt as a server-side Fabric mod.**
Players join with a vanilla client and the resource pack. No client mod.

`Minecraft 26.3` · `Fabric Loader 0.20.1+` · `Fabric API` · `Java 25`

> **Status: work in progress.** Puff has been built before. The other ported gems (Astra, Fire, Flux, Life, Speed, Strength, Wealth) need in-game testing. Gold and the 5.2 events are not ported.

## Install

1. Build the jar (below) and put it in your server's `mods/` folder with Fabric API.
2. Give players the [BlissGems resource pack](https://github.com/ItzJustNett/blissgems/releases/download/resourcepack-latest/BlissGems-Full-Resourcepack.zip), or set it as the server pack. The action bar icons and font come from it.
3. Start the server. Settings appear in `config/blissgems/config.yml`.
4. `/bliss give <player> puff_gem_t2`

## Controls

Click abilities are on by default. Toggle them with `/bliss toggle_click`. Clicks only count with the gem in your **main hand**.

| Input | Puff ability | Tier |
|---|---|---|
| Right click | Dash | 1 |
| Shift + right click | Breezy Bash | 2 |
| Left click (air or block) | Group Bash | 2 |
| Shift + left click (air or block) | Updraft | 2 |

Hitting an entity never fires a left-click ability.

### The offhand trick

Keep the gem in your offhand for its passives. When you want an ability, press **F** to move it to your main hand, click, then press **F** again.

Set `ability-bindings.offhand-swap: false` for the plugin's original controls, where F triggers abilities and never moves a gem.

With click abilities off, use `/bliss ability:main`, `ability:secondary`, `ability:tertiary` or `ability:quaternary`.

## Gem protection

With `gems.prevent-drop` on, a gem cannot be dropped, thrown out of the inventory, put in a container, bundle, item frame or armor stand, and you keep it when you die. `gems.single-gem-only` stops you picking up or taking a second one. Creative mode skips these checks.

## Energy and items

- Dying costs energy and killing a player gives it, with the plugin's config values.
- `/bliss withdraw` turns one energy into an Energy Bottle.
- Right click an Energy Bottle, Gem Upgrader or Gem Trader to use it.
- `/bliss smp start` hands out first gems. Later players get one when they join.
- The trader and first gem pick from `gems.enabled`. Set unported gems to `false` while testing.

## Crafting

`config/blissgems/recipes.yml` works like the plugin's. Gem Fragment, Gem Trader and Gem Upgrader can be crafted; recipes for unported items stay off. The mod writes them to a `blissgems_recipes` data pack in your world folder and reloads data packs when they change.

## Combat and enchants

- Ender pearls get the config cooldown.
- Holding a gem in your offhand does extra damage to Broken (0 energy) players.
- Your gem enchants the item in your main hand, and the enchant comes off when you put it away.
- Anvil and enchanting table results obey `enchant-limiter.limits`.
- `/bliss ability` shows your controls; `/bliss set_ability <slot> <input>` changes them.

## Configuration

`config/blissgems/config.yml` uses the plugin's layout and key names, so you can copy your old file in. The one new key is `ability-bindings.offhand-swap`. Apply edits with `/bliss reload`. Changes made from the menus are saved in `overrides.yml`, which wins over `config.yml`.

**Most keys do nothing yet**, because the feature they control isn't ported. These work now: energy values; gem protection; SMP start; upgrader, trader and energy bottle settings; crafting, combat, auto-enchant and enchant limits; Puff cooldowns, damage, radius, knockback and jump/launch strength; ability bindings; the click and energy messages.

The earlier `config/blissgems.properties` is no longer read.

## Commands

| Command | Who |
|---|---|
| `/bliss` or `/bliss menu` | everyone (admins get the control screen) |
| `/keybinds` | everyone: which click runs each of your gem's abilities |
| `/bliss info`, `energy` | everyone |
| `/bliss toggle_click` | everyone |
| `/bliss trust <player>` / `untrust <player>` | everyone |
| `/bliss withdraw` | everyone |
| `/bliss stats [top\|me\|gems]`, `achievements`, `trusted` | everyone |
| `/bliss transfer <player> <item> [amount]` | everyone |
| `/bliss reroll`, `giveitem`, `whoowns`, `clearcds`, `nocdtoggle` | operators |
| `/bliss ability` / `set_ability` | everyone |
| `/bliss smp start` | operators |
| `/bliss give <player> <gem> [tier]` or `<item>` | operators |
| `/bliss energy <player> set\|add\|remove <amount>` | operators |
| `/fixgems [player\|all]`, `/bliss oraxen <true\|false>` | operators |
| `/news` | everyone |
| `/fixhearts [player]`, `/fixedhearts everyone <true\|false>` | operators |
| `/bliss reload` | operators |

`/bg` and `/gems` work as aliases.

## Progress

- [x] Item list with resource pack model numbers
- [x] Energy, saved cooldowns, trust
- [x] Puff abilities, double jump, hit launch, fall immunity
- [x] `config.yml`
- [x] Puff action bar with the pack's icons and HUD font
- [x] Click abilities and offhand swapping
- [x] Gem protection (drop, storage, death, one-gem limit)
- [x] First gem, `/bliss smp start`, energy bottle and withdraw, upgrader, trader
- [ ] Astra, Fire (code written, needs in-game testing)
- [ ] Life (code written, needs in-game testing)
- [ ] Flux
- [ ] Strength (code written, needs in-game testing)
- [ ] Speed, Wealth (code written, needs in-game testing)
- [ ] Gold
- [x] Gems are nautilus shells, item owners
- [ ] Puff enchants, sculk immunity, landing effects
- [x] Recipes, combat rules, auto-enchants, enchant limits, ability rebinding
- [ ] Repair Kit, Revive Beacon, Prismatic Edge (code written, needs in-game testing)
- [ ] Spawn Beacon, Restoration Book (simple animation), Tempered Mace (needs in-game testing)
- [x] Wealth villager discount (needs testing)
- [x] Ritual animations: first gem, reroll, Restoration, Revive Beacon (needs testing)
- [x] Stats, achievements, most remaining commands (needs testing)
- [x] /bliss player and admin screens, including the config editor (needs testing)
- [x] /news, /fixhearts, /fixedhearts (needs testing)
- [ ] Gold commands (they need the Gold gem), regions
- [ ] BlissMythics

## Build

Push to GitHub and download the `blissgems-fabric` artifact from **Actions**. Or run `gradle build` with JDK 25 and Gradle 9.9; the jar is in `build/libs/`.

## Credits and license

BlissGems is by [ItzJustNett](https://github.com/ItzJustNett/blissgems). The original is **All Rights Reserved**, and this port keeps that license. Get the author's permission before redistributing it.
