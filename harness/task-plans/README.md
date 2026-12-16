# Task plans (harness catalog)

Stable format for **per-task** lab runs (usually **one step = one activity type**). Crafting and
smelting ride along with the test that gathered materials — never a separate catalog task. See
**`ACTIVITY-SUITE.md`** for the full task list, estimates, and caps. Another workstream can own
canonical narrative in `route-plans.yml`; this repo loads harness plans from `catalog.yaml`.

Autonomous test/fix loop (agents-1): **`FIX-LOOP-AGENT.md`** — judge + fixer research before deciding.

## Version

`catalog.version` must be `1`. Bump only when fields change in an incompatible way.

## Task entry

| Field | Meaning |
|--------|---------|
| `profile` | World preset key under `profiles` (`overworld_flat`, `full_dimensions`, …). |
| `full` | Whole-task run: `count`, `item`, `timeout` (seconds). Optional `said` for spoken missions. |
| `steps` | Ordered checklist for reporting and isolated step runs. |

## Step entry

| Field | Meaning |
|--------|---------|
| `id` | Stable slug (most tasks use `run`). CLI: `--step run`. |
| `activity` | Activity type for reporting: `explore_navigate`, `mining`, `combat`, … |
| `label` | Human title. |
| `expected_sec` | Per-step estimate; harness kill timeout ≈ **2×** this (max 180s) — see `caps.py`. |
| `done_match` | Case-insensitive substring matched against Foreman `done` event details on **full** runs. |
| `isolate` | Mini skill run: `count`, `item`, `timeout`, `spot` (`spawn` or `skills`), and **`setup`** (preferred) or legacy `kit`. |

### Trip `setup` (canonical start state)

The plans agent owns **`isolate.setup`** in `catalog.yaml`. Before the trip clock starts, the harness
writes `trip-setup.json`, the lab plugin applies it (clear inventory, worn armor, hotbar slots, tool
damage, vitals, effects, XP, position, dimension, time/weather, exploration memory reset), then
**verifies** the live state. Mismatches end the trip with outcome **`bad_setup`** (not a helper failure).

| Field | Meaning |
|--------|---------|
| `inventory.slots` | `{index: 0-35, item, count, damage?}` — hotbar is 0–8. |
| `inventory.armor` | `head` / `chest` / `legs` / `feet` / `offhand` as item id or `{item, count, damage}`. |
| `inventory.held_slot` | Selected hotbar slot (0–8). |
| `hotbar` / `pack` | Shorthand lists (merged into `slots`); `kit: [item:count]` is legacy shorthand. |
| `vitals` | `{health, food, saturation}`. |
| `effects` | `[{type, amplifier?, duration_ticks?}]`. |
| `experience` | Total XP. |
| `position` | `{x, y, z, yaw?, pitch?}` — if omitted, harness uses the task `spot`. |
| `dimension` | Bukkit world name (defaults to the lane world). |
| `world` | `{time, weather: clear\|rain\|storm, difficulty: peaceful\|easy\|normal\|hard}`. Harness defaults to **easy** (applied and verified). |
| `memory` | `{exploration: false}` keeps the prospector map; default clears it on setup. |

## Coordination with generated plans

When a generated plan lands (e.g. sequential long-task + dragon write-ups):

1. Keep **`id`** values or provide a one-time rename map in PR notes.
2. Prefer **`done_match`** strings that match real `done` log lines from the plugin.
3. Put dragon / nether / end tasks on **`full_dimensions`** so the harness enables those dimensions.

### Ender Dragon milestones (`group: dragon`)

Each milestone is a **separate catalog task** (not steps under `ender-dragon`). The harness runs
one isolated step per task: its own `isolate.kit`, `isolate.spot`, **180s cap**, results under
`scripts/results/task-tests/pass-<id>/<task-id>/`, and history keys `task_id:step_id`.

Stable task ids (edit labels / `done_match` / kits in place; one `run` step each):

| Task id | Activity | Intent |
|---------|----------|--------|
| `nether-portal` | building_placing | Build and light a portal |
| `nether-fortress` | explore_navigate | Reach a fortress |
| `blaze-rods` | combat | Collect blaze rods |
| `pearls-and-eyes` | trading_bartering | Piglin barter + craft eyes |
| `stronghold` | explore_navigate | Find the stronghold |
| `end-enter` | building_placing | Fill and use the end portal |
| `dragon-fight` | combat | Defeat the dragon |

Set `enabled: true` on a task when its plan and lab setup are ready. List them with
`task-tests.sh list --group dragon --all`. Run the suite with
`task-tests.sh <pass> --group dragon` (only enabled tasks).

## Default run mode

`task-tests.sh` defaults to **`--mode step`**: each enabled task runs its single isolated step with the head-start `isolate` kit/spot. Kill timeout is **`min(2 × expected_sec, 180s)`** (`TASK_TEST_TIMEOUT_MULTIPLIER`, `TASK_TEST_MAX_STEP_SECONDS`). Optional catalog `isolate.timeout` must not exceed that cap — `validate` fails otherwise.

## Future: full end-to-end runs

Not enabled in the harness yet — only **step** trips run. Catalog `full` blocks are kept so
`done_match` / `expected_sec` can be documented against eventual full runs.

When we turn them on later:

1. Re-enable runner full trips in `scripts/task_testing/runner.py` and CLI `--mode full` in `task_tests.py`.
2. Enforce `TASK_TEST_FULL_CAP_SECONDS` (default 900s) per full trip; use `long_full: true` to skip very long full blocks in mixed passes if we bring back `--mode both`.
3. Add **`steps`** for boss/long arcs first (e.g. `ender-dragon`); do not ship a single “kill the dragon” full run until steps exist and pass in isolation.
4. Enable tasks with `enabled: true` only after their steps are in the catalog.

## Harness stack (default for `task-tests.sh`)

Each run enables visual review (maps, clips, inefficiency moments, vision review when an API key is set),
helper memory + supervisor in the plugin, and merges `scripts/results/task-tests/failure-memory.sqlite`
into the lane database before trips so the failure index learns across passes.

## Files

- `catalog.yaml` — all tasks.
- `schema.md` — this document.