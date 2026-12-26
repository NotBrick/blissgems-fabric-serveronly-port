# BlissGems for Fabric 26.3 (port in progress, not yet compiled)

Server-side. Players need no mod. Needs Fabric Loader and Fabric API.

## Build
Push this folder to a GitHub repo (keep `.github`). Under Actions > build, download the `blissgems-fabric` artifact.
Or locally with JDK 25 and Gradle 9.9: `gradle build`, jar in `build/libs/`.
If the build fails, send back the error log.

## Ported
- All 36 items from the plugin's item list, same base items and custom_model_data (gem energy offsets included)
- Energy (kill/death), saved cooldowns, trust/untrust
- Puff gem: dash, breezy bash, group bash, updraft, double jump, hit launch, no fall damage
- `blissgems:ability` and `blissgems:gemdata` channels
- `/bliss ability:*`, `give <player> <item>`, `energy <player> <n>`, `info`, `trust`, `untrust`

## Not ported yet
- Other gems (Astra, Fire, Flux, Life, Speed, Strength, Wealth, Gold), BlissMythics
- Right-click activation and ability rebinding (use commands or keybinds for now)
- Gem protection: gems can currently be dropped, stored and are dropped on death; no one-gem limit
- Custom item behaviour (upgrader, trader, repair kit, beacons, rituals, maces, Prismatic Edge) and item enchants
- Recipes, GUIs, stats, achievements, regions, first-join gem, zero-energy bans
- Puff's enchants, sculk immunity, farmland protection and landing ring effect

Settings are in `config/blissgems.properties`. This does not read the plugin's saved player data.
