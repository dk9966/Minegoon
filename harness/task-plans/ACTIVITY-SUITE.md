# Task suite by activity type

Boundaries follow **activity**, not items. Crafting and smelting are never separate tests; they finish the test that gathered materials.

| Task id | Activity | Est (s) | Cap (~2×) | Finish line |
|---------|----------|--------:|----------:|-------------|
| `wooden-pick` | explore_navigate | 120 | 180 | `wooden_pickaxe` |
| `stone-pick` | mining | 150 | 180 | `stone_pickaxe` |
| `stone-kit-furnace` | mining | 150 | 180 | `furnace` (stone kit + place) |
| `iron-ingots` | mining | 120 | 180 | `iron_ingot` ×3 (mine + smelt) |
| `bucket` | mining | 120 | 180 | `bucket` (mine iron + smelt + craft) |
| `shield` | explore_navigate | 90 | 180 | `shield` (wood + craft) |
| `torches` | mining | 120 | 180 | `torch` ×32 (coal + craft) |
| `water-bucket` | explore_navigate | 60 | 120 | `water_bucket` |
| `cooked-beef` | combat | 120 | 180 | `cooked_beef` ×4 (hunt + cook) |
| `bread` | farming | 150 | 180 | `bread` ×3 |
| `white-bed` | combat | 120 | 180 | `white_bed` (wool + craft) |
| `string-night` | combat | 120 | 180 | `string` ×4 (night spiders) |
| `diamonds-descend` | mining | 120 | 180 | deepslate (kit + descend) |
| `diamonds-mine` | mining | 120 | 180 | `diamond` ×1 |
| `diamonds-return` | return_pathing | 90 | 180 | `diamond` (surface) |
| `skill-bedrock` | other | 20 | 45 | refuse impossible |

**Dragon** (`group: dragon`, disabled until plans agent enables):

| Task id | Activity | Est (s) | Cap | Finish line |
|---------|----------|--------:|----:|-------------|
| `nether-portal` | building_placing | 120 | 180 | portal / obsidian |
| `nether-fortress` | explore_navigate | 150 | 180 | fortress |
| `blaze-rods` | combat | 120 | 180 | `blaze_rod` ×3 |
| `pearls-and-eyes` | trading_bartering | 150 | 180 | `eye_of_ender` ×12 |
| `stronghold` | explore_navigate | 150 | 180 | stronghold |
| `end-enter` | building_placing | 120 | 180 | end portal |
| `dragon-fight` | combat | 180 | 180 | dragon |

No full end-to-end dragon run. Align narrative detail with `server/src/main/resources/route-plans.yml` on the route-plans branch; harness times are shorter caps for step-isolated lab runs.

Activity enum in catalog: `explore_navigate`, `mining`, `combat`, `trading_bartering`, `farming`, `building_placing`, `return_pathing`, `other`.