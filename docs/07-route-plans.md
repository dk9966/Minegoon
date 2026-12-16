# Route plans and lab tasks

Written December 16, 2026. Short player routes for the long-task suite, split diamond and Ender jobs, and harness fixtures.

**Machine-readable source:** `server/src/main/resources/route-plans.yml`  
**Caps for the harness:** `timeout_seconds` on each route and step (`estimate_seconds` is expected time at Minegoon pace on seed `minegoon`, from `docs/05-long-tasks.md` at real game speed).  
**Listing:** `python3 scripts/route_plans.py table`

## State block

Each step has a `state` with:

- `world` (`lane`), `dimension`, `position` (`spawn`, `spread` + x/z, or `coords` + x/y/z)
- `time`, `clear_weather`, `health`, `food`, `saturation`, `effects`
- `items`: `{id, count, slot, durability_pct?}` — slots `hotbar.0–8`, `inventory.9–35`, `armor.*`, `off_hand`

The plugin logs a matching route on `get` plan (`route` job line). Missions see it on `plan_preview`. Applying state in the lab: `task-tests.sh` writes `trip-setup.json` from each step's `state` (see `scripts/task_testing/route_tasks.py`) and runs `lane trip-setup` before the clock. Harness caps use **max(2× `estimate_seconds`, estimate + 60s)** early, then tighten from trip history — not the YAML `timeout_seconds` (~1.3×). Skip **`suite_diamond`** (full 1800s E2E); run `diamond_*` steps instead.

## How this relates to the helper today

| Area | Plan | Helper today | Cost of gap |
|---|---|---|---|
| Stone / cobble | Open stone at cliff or cave mouth | May search flooded caves for stone | Drown (fixed) or slow detours |
| Iron | Cave → cliff → cavern toward mountains | Same moves; shallow spawn caves → long surface walks | 20+ min, second-night deaths |
| Bucket / shield | Craft after ingots | Recipe planner OK; historic miss on craft step | Stops at ingots |
| Water | Bucket on water block | Fixed bucket use; was clicking adjacent block | Timeouts on one lake |
| Bread | Village harvest or grow | Often `harvest` with no wheat at spawn | Fail until village or grow |
| Bed / sheep | Temperate biomes only | Same biomes in knowledge; jungle spawn sparse | Roam timeouts |
| String | Night hunt with weapon | Fighter runs by default | Few kills / timeout |
| Diamonds | Four short lab routes | One `get 3 diamond`; deep kit + caves | Return path, worn picks |
| Ender chain | Eight standalone tasks; pearls via piglin barter + gold armor | Not in MVP / lab (Nether off) | N/A until dimensions ship |

Pearls: **primary** piglin barter (`ender_piglin_pearls`) in full gold armor; endermen only as fallback in prose.

**Fortress:** `ender_find_fortress` — pie-ray via mission tool `spawner_profiler` (profiler block-entity signal, no coords); triangulate by rotating/walking chunk borders; default travel nether **±X** when no signal. **Stronghold:** `ender_locate_stronghold` — **eyes of ender only** (throw, walk hundreds of blocks, triangulate; pick up drops; dig down when eye falls).

## Suggested run order

1. Long-suite routes `suite_*` (match `docs/05-long-tasks.md` goals).  
2. `suite_bread_grow_wheat` if `suite_bread` fails with no wheat.  
3. Diamonds: `diamond_kit` → `diamond_descend` → `diamond_mine_three` → `diamond_return` (or `suite_diamond` end-to-end).  
4. Ender: `ender_nether_portal` → … → `ender_kill_dragon` when Nether/End are enabled.