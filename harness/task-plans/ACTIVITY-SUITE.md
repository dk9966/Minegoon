# Task suite by activity type

Boundaries follow **activity**, not items. Crafting/smelting ride along. **No strip or branch mining for ores.** All runs use **easy** difficulty (`trip-setup` sets and verifies `world.difficulty`; hostiles spawn with reduced damage).

Caps: generous until 6 successes per step, then history-tightened (`caps.py`). Table: **est** and **generous cap** (≈4× est, max 480s).

## Runnable overworld + dragon (enabled)

| Task id | Activity | Est (s) | Generous cap | Finish line |
|---------|----------|--------:|-------------:|-------------|
| `wooden-pick` | explore_navigate | 120 | 480 | `wooden_pickaxe` |
| `stone-pick` | mining | 150 | 480 | `stone_pickaxe` |
| `stone-kit-furnace` | mining | 150 | 480 | `furnace` |
| `mine-coal` | mining | 150 | 480 | `torch` ×32 |
| `mine-iron` | mining | 150 | 480 | `iron_ingot` ×3 |
| `bucket` | mining | 120 | 480 | `bucket` |
| `shield` | explore_navigate | 90 | 360 | `shield` |
| `water-bucket` | explore_navigate | 60 | 240 | `water_bucket` |
| `cooked-beef` | combat | 120 | 480 | `cooked_beef` ×4 (cows) |
| `bread` | farming | 150 | 480 | `bread` ×3 |
| `white-bed` | combat | 120 | 480 | `white_bed` (sheep) |
| `string-cobweb` | explore_navigate | 120 | 480 | `string` ×4 (shears on cobwebs) |
| `diamonds-descend-bottom` | explore_navigate | 160 | 480 | deepslate at ~Y -58 |
| `diamonds-tunnel-mine` | mining | 200 | 480 | `diamond` ×1 |
| `diamonds-return` | return_pathing | 90 | 360 | `diamond` surface |
| `skill-bedrock` | other | 20 | 80 | refuse |
| `end-enter` | building_placing | 120 | 480 | end portal (eyes in kit) |
| `dragon-fight` | combat | 180 | 480 | dragon + bow kit |

### Diamond descend

Head toward **mountains** → large **cave mouth** on base/flank → follow open cave down to **Y -55 to -59** (route only).

### Diamond mine

**Small narrow tunnels** at the bottom; scan walls for exposed ore; move to another tunnel if dry — never strip/branch.

## Deferred (in catalog, not run)

| Task id | Reason |
|---------|--------|
| `string-night` | Peaceful: spiders do not spawn → use `string-cobweb` |
| `blaze-rods` | Peaceful: blazes do not spawn |
| `pearls-and-eyes` | Peaceful: piglins do not spawn |
| `nether-portal` | Disabled until dragon milestone wiring |
| `nether-fortress` | Disabled until milestone wiring |
| `stronghold` | Disabled until milestone wiring |

Kits omit swords/shields unless the task still needs them (e.g. `dragon-fight` keeps bow for crystals).