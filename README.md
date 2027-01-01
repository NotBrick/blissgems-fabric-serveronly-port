# 💎 BlissGems for Fabric

**The BlissGems Paper plugin, rebuilt as a server-side Fabric mod.**
Players join with a vanilla client and the resource pack. No client mod.

`Minecraft 26.3` · `Fabric Loader 0.20.1+` · `Fabric API` · `Java 25`

> **Status:** all eight gems (Astra, Fire, Flux, Life, Puff, Speed, Strength, Wealth) are ported and tested in game. The Gold gem, progression features and the 5.2 events are not ported.

## Install

1. Build the jar (below) and put it in your server's `mods/` folder with Fabric API.
2. Give players the [BlissGems resource pack](https://github.com/ItzJustNett/blissgems/releases/download/resourcepack-latest/BlissGems-Full-Resourcepack.zip), or set it as the server pack. The action bar icons and font come from it.
3. Start the server. Settings appear in `config/blissgems/config.yml`.
4. `/bliss give <player> puff_gem_t2`

Updating from an older build? Your existing `config.yml` is kept, so new default values only apply if you delete it (or edit it by hand).

## Controls

Run **`/keybinds`** in game to see the clicks for your current gem, including any you have rebound. Click abilities are on by default (`/bliss toggle_click`), and only count with the gem in your **main hand**.

| Gem | Right click | Shift + right click | Left click | Shift + left click |
|---|---|---|---|---|
| Astra | Astral Daggers | Astral Projection | Dimensional Drift | Dimensional Void |
| Fire | Fireball | Campfire | Crisp | Meteor Shower |
| Flux | Flux Beam | Ground | Flashbang | Kinetic Burst |
| Life | Heart Drainer | Circle of Life | Vitality Vortex | Heart Lock |
| Puff | Dash | Breezy Bash | Group Bash | Updraft |
| Speed | Blur | Speed Storm | Terminal Velocity | Gale Clouds |
| Strength | Chad Strength | Frailer | Shadow Stalker | Nullify |
| Wealth | Unfortunate | Rich Rush | Item Lock | Amplification |

Every Strength and Wealth ability needs Tier 2. For the other gems, only the right click ability works at Tier 1 (Flux also has Static Burst). Hitting an entity never fires a left-click ability.

Extras:
- **Astra:** shift-click a mob to capture it, `/bliss release` to let it out.
- **Flux:** Static Burst stores damage you take for 5s and adds it to your next melee hit (20 HP cap). At Tier 1 it is shift + right click; at Tier 2 use `/bliss ability:quinary` or bind it with `/bliss set_ability quinary <input>`.
- **Flux:** `/bliss charge` opens the charging station, `/bliss conduction` jumps to nearby copper.
- **Speed:** Lightning Backstab has no click by default. Use `/bliss ability:quinary` or bind it.
- **Wealth:** `/bliss pockets`.
- **Prismatic Edge:** shift + left click fires the beam. Its cooldown shows on the action bar.

### The offhand trick

Passives only work while the gem is in your offhand or main hand. Keep it in your offhand for its passives. When you want an ability, press **F** to move it to your main hand, click, then press **F** again.

Set `ability-bindings.offhand-swap: false` for the plugin's original controls, where F triggers abilities and never moves a gem.

With click abilities off, use `/bliss ability:main`, `ability:secondary`, `ability:tertiary` or `ability:quaternary`.

## Energy stages

| Energy | Stage | Cooldowns |
|---|---|---|
| 5 and up | Pristine | x1.0 |
| 4 | Scratched | x1.15 |
| 3 | Cracked | x1.35 |
| 2 | Shattered | x1.6 |
| 1 | Ruined | x2.0, abilities locked |
| 0 | Broken | passives off, takes x2 damage from gem holders |

Turn stages off with `/bliss energystages false` (on with `true`), or `energy.stages.enabled` in `config.yml`. The ability and passive locks at 1 and 0 energy stay either way. The egg's halving stacks with the stage multiplier.

## Dragon Egg

While the egg is anywhere in your inventory:
- every gem ability cooldown is halved (it applies to cooldowns that start while you carry it)
- you have 20 hearts

Both values are under `dragon-egg` in `config.yml`.

## Cooldowns

Default ability cooldowns, in seconds:

| Gem | Cooldowns |
|---|---|
| Astra | Daggers 25, Projection 75, Drift 90, Void 105 |
| Fire | Fireball 60, Campfire 105, Crisp 75, Meteor Shower 105 |
| Flux | Static Burst 50, Beam 195, Ground 45, Flashbang 45, Kinetic Burst 65, Conduction 3 |
| Life | Drainer 50, Circle of Life 105, Vortex 50, Heart Lock 75 |
| Puff | Double jump 5, Dash 20, Breezy Bash 35, Group Bash 75 |
| Speed | Blur 35, Storm 110, Terminal Velocity 55, Gale Clouds / Backstab 60 |
| Strength | Frailer 50, Nullify 50, Shadow Stalker 90 |
| Wealth | Unfortunate 90, Item Lock 75, Amplification 180, Rich Rush 540 |

## Gem protection

With `gems.prevent-drop` on, a gem cannot be dropped, thrown out of the inventory, put in a container, bundle, item frame or armor stand, and you keep it when you die. `gems.single-gem-only` stops you picking up or taking a second one. Creative mode skips these checks.

## Energy and items

- Players start with 5 energy, out of a maximum of 10. Dying costs 1 and killing a player gives 1.
- A killer already at max energy leaves the energy on the floor as a bottle (`energy-bottle.drop-enabled`).
- `energy.natural-death-drop: true` drops a bottle on deaths with no player killer. `energy.natural-death-loss: false` stops those deaths costing energy at all.
- `/bliss withdraw` turns one energy into an Energy Bottle.
- Right click an Energy Bottle, Gem Upgrader or Gem Trader to use it.
- `/bliss smp start` hands out first gems. Later players get one when they join.
- The trader and first gem pick from `gems.enabled`.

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

### Flux Flow State

Sprinting, jumping, mining, shooting and hitting build stacks of Speed and Haste. Tune it under `passives.flux.flow` in `config.yml`.

### Restarting the SMP

`/bliss smp stop` resets everyone's energy and removes their gems, including offline players'. `/bliss smp start` runs the gem rituals again.

### Tuning abilities

Everything under `abilities:` in `config.yml` is used: cooldowns, durations, damage, ranges, radii and potion levels, grouped by ability. A level of `0` turns that effect off.

### Items and their powers

`config/blissgems/items.yml` lists every custom item: base item, model number, name and lore, plus optional enchantments, durability, bonus damage, hit cooldown, hit effects, held effects and anvil caps. The comments at the top of the file show the format. Apply with `/bliss reload`.

Some keys from the plugin belong to features that aren't ported and have no effect. The earlier `config/blissgems.properties` is no longer read.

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
| `/bliss release`, `souls`, `charge`, `conduction`, `pockets` | gem owners |
| `/bliss setwatts <player> <watts>`, `getwatts <player>` | operators |
| `/bliss energystages [true\|false]` | operators |
| `/bliss update` | operators |
| `/bliss energydrops [naturaldrop\|naturalloss\|maxdrop] [true\|false]` | operators |
| `/bliss smp start` | operators |
| `/bliss give <player> <gem> [tier]` or `<item>` | operators |
| `/bliss energy <player> set\|add\|remove <amount>` | operators |
| `/fixgems [player\|all]`, `/bliss oraxen <true\|false>` | operators |
| `/news` | everyone |
| `/fixhearts [player]`, `/fixedhearts everyone <true\|false>` | operators |
| `/bliss reload` | operators |

`/bg` and `/gems` work as aliases.

## Not ported

- Gold gem and its commands
- Progression features, 5.2 events, regions, villagers .etc
- BlissMythics

## Credits and license

BlissGems is by [ItzJustNett](https://github.com/ItzJustNett/blissgems). The original is **All Rights Reserved**.

## Auto-update

Every push to the default branch builds a release tagged `build-<number>`. On start, the server downloads a newer one and installs it as it shuts down, so it loads on the following start. `/bliss update` checks at any time. Turn the start-up check off with `auto-update.enabled: false`. The jar keeps its old file name.

## Flux grounding

A grounded target cannot walk, jump, double jump, glide, riptide or pearl. Ground does this on command, and 60% of arrow hits do it while Flux is held (`passives.flux.arrow-ground-chance`, `abilities.durations.flux-arrow-ground`).
