# Task test fix loop

Autonomous loop: **short step tests** (hard caps, no full Ender Dragon E2E) → cheap vision/detectors →
**premium judge** (research-first, condensed evidence, budget cap) → **this log** → code/plan/harness fixes → retest.

Judge and fixer **research before deciding** (wiki, speedrun strats, reference bots); cite in diagnosis. Agent playbook: `harness/task-plans/FIX-LOOP-AGENT.md`.

Runs belong on **agents-1** when reachable (`infra/agents/run-task-pass.sh`). Cloud agents without SSH/Tailscale to that host commit harness changes here and mark passes **pending agents-1**.

## Sequencing (owner)

1. **Plans agent first** — merged **PR #53** → `route-plans.yml` + `plans_status.source: route-plans` + `ready: true`.
2. Harness loads **30 step tasks** (30 enabled except `suite_diamond` skipped); **easy** difficulty on every trip; combat routes (`suite_string`, `ender_blaze_rods`, `ender_piglin_pearls`, dragon steps) in the loop.
3. **Trip-setup** applies each step `state` before the clock; caps **max(2× estimate, estimate + 60s)** then tighten from history (not YAML 1.3× caps).
4. **Fix-loop lab runs** on agents-1 when reachable; cloud VM has no Docker.

Gate: `scripts/task_testing/plans_gate.py` (also invoked from `run-task-pass.sh`).

## Pass fix-loop-1 (route-plans harness)

- **When:** 2026-12-16 (harness merged; lab pending)
- **Revision:** `5f01626` on `cursor/per-task-testing-8d44` (PR #53 + trip-setup/caps wiring)
- **Runner:** **pending agents-1** — cloud VM has no Docker; `agents-1` hostname does not resolve here (needs Tailscale/SSH from owner network)
- **Trips:** 0 live | **Result:** validate OK (30 tasks, 27 enabled); quick smoke not run without Docker

### Harness delta this pass

- Tasks sourced from `route-plans.yml` via `route_tasks.py` (`plans_status.source: route-plans`, `ready: true`).
- **Skipped:** `suite_diamond` full trip (1800s); diamond chain uses `diamond_kit` / `diamond_descend` / `diamond_mine_three` / `diamond_return`.
- **Difficulty:** easy (set + verify in trip-setup); supervisor hostile advisories unchanged.
- **Trip-setup:** each step `state` → `isolate.setup`; plugin verifies before `run_one` clock.
- **Caps at runtime:** `step_enforced_cap` = generous `max(2×est, est+60s)` until 6 successes, then p90×1.35 (YAML `timeout_seconds` is planning only).

### Pass rates / timing

_Not run — start on agents-1:_

```bash
export OPENROUTER_API_KEY=...
export FIX_LOOP_CHANGES="Route-plans harness: skip suite_diamond; 2x caps; trip-setup from step state"
cd /srv/agents/repos/Minegoon && git fetch && git checkout cursor/per-task-testing-8d44 && git pull
PREMIUM_JUDGE=1 infra/agents/run-task-pass.sh fix-loop-1 quick
```

Quick runs `suite_stone_pickaxe__0` and `suite_bread__0` only. Full step loop: `fix-loop-1 full-steps` or pass id + comma task list.

### Fixes applied this pass

- Merged PR #53 (`route-plans.yml`, `RoutePlans.java`, docs).
- Wired `load_task_plans()` → route steps; smoke task ids updated.
- Plugin/harness fixes ship on the branch only; agents-1 builds the jar when the pass runs (no Apex deploy in the loop).

## Pass fix-loop-1 (agents-1 run + harness merge)

- **When:** 2026-12-16
- **Revision:** `3e8e763` on `cursor/per-task-testing-8d44` (includes agents-1 harness merge `f599673`)
- **Runner:** agents-1 — real run **0/2** quick (`stone_pickaxe`, `bread`)
- **Owner re-run:**

```bash
export OPENROUTER_API_KEY=...
export FIX_LOOP_CHANGES="3e8e763 fix-loop-1 harness + plugin fixes (spawn, pass checks, vision)"
cd /srv/agents/repos/Minegoon && git fetch && git checkout cursor/per-task-testing-8d44 && git pull
PREMIUM_JUDGE=1 infra/agents/run-task-pass.sh fix-loop-2 quick
```

### Diagnosed (0/2)

1. Suffocation at spawn y=64 (terrain column).
2. `said` used step `where` (“Table”) → crafted crafting table instead of bread.
3. Pass counted on conversation end, not inventory/done check.
4. `REPEATS` read at import → quick ran 3×.
5. `task_tests.py` not executable → `document-pass` failed.
6. No PNG/MP4 (lane snapshot + frames).
7. `UUID id cannot be null`, cross-world distance on `come`, plan stalls.

### Fixes in `3e8e763`

- **Trip-setup:** safe surface (highest solid + air feet/head) in `TripSetup.java`.
- **Routes:** step tasks use `get` (no `said` / `where` text).
- **Pass:** `goal_check.py` inventory verification; terminal task/mission wait loop.
- **Repeats:** `test_repeats()` at run time; `task_tests.py` executable.
- **Vision:** explicit `lane snapshot`; trip `spectator.mp4` + frame PNG copies.
- **Plugin:** console `come` uses task home; `GearTools` skips null owner; `Homecoming` same-world distance.

## Pass fix-loop-2 (agents-1 quick)

- **Revision:** `c237a86` on `cursor/per-task-testing-8d44` (includes merge `agents1-fix-loop-2-fixes`)
- **Runner:** agents-1 quick after `76ef627` — spawn OK; log/bread/delivery/judge issues below.

### Diagnosed

1. `get 1 log` → unknown item `log`; bot idle.
2. Bread: 3 wheat + table but roamed for wheat instead of crafting.
3. Deliver throws items → empty inventory vs done-check.
4. Premium judge missed chat line about unknown item.

### Fixes in `c237a86`

- **`ItemSet.resolve`:** families (`log`, planks, wool, …); goals stored as `set|…` in tasks DB; trip-setup accepts family ids.
- **Bread/craft:** no `supply()` packing on craft/smelt steps.
- **Lab/console:** skip `Deliver` so goals stay in inventory; empty plan finishes only when `have >= count`.
- **Harness merge:** `goal_check` counts `Here you go:` deliveries + log family; vision/pipeline tweaks.
- **Judge:** chat errors surfaced first in condensed evidence.

```bash
cd /srv/agents/repos/Minegoon && git pull && PREMIUM_JUDGE=1 infra/agents/run-task-pass.sh fix-loop-3 quick
```

## Pass fix-loop-0

- **When:** 2026-12-16 (harness only)
- **Revision:** see PR #52 (`cursor/per-task-testing-8d44`)
- **Runner:** cursor cloud VM — **no Docker**; **agents-1 not reachable** (hostname unresolved)
- **Trips:** 0 live | **Result:** infrastructure wired, lab run pending

### Pass rates (per step)

_No trips on this VM._

### Diagnosed problems

_None (no lab run)._

### Fixes applied this pass

- Per-step **trip setup** apply/verify in the lab plugin (`trip-setup.json`); failures are `bad_setup`.
- **Premium judge** on condensed evidence with cache + per-pass USD budget.
- **Fix-loop doc** auto-append from each pass (`docs/08-task-test-fix-loop.md`, `pass-*/fix-loop-section.md`).
- **Failure index merge** moved to after successful setup so trip-start state is not polluted before verify.
- **agents-1** runner script: `infra/agents/run-task-pass.sh` (6 GB cap, `nice 10`, recordings under `/srv/agents/runs/minegoon/`).

### Next

Superseded by route-plans merge (below).

## Pass fix-loop-0b (activity-type catalog)

- **When:** 2026-12-16 (harness / catalog only)
- **Runner:** cursor cloud VM — **no Docker**; **agents-1 not reachable**
- **Trips:** 0 live | **Result:** merged task list + per-step caps before fix-loop-1

### Enabled overworld suite (activity → task)

| Activity | Tasks |
|----------|--------|
| `explore_navigate` | `wooden-pick`, `shield`, `water-bucket` |
| `mining` | `stone-pick`, `stone-kit-furnace`, `iron-ingots`, `bucket`, `torches`, `diamonds-descend`, `diamonds-mine` |
| `combat` | `cooked-beef`, `white-bed`, `string-night` |
| `farming` | `bread` |
| `return_pathing` | `diamonds-return` |
| `other` | `skill-bedrock` |

Dragon (`group: dragon`, disabled): `nether-portal` (build), `nether-fortress` / `stronghold` (explore), `blaze-rods` / `dragon-fight` (combat), `pearls-and-eyes` (trading), `end-enter` (build). Estimates and caps: `harness/task-plans/ACTIVITY-SUITE.md`.

### Fixes applied this pass

- Rewrote `catalog.yaml` to one step per activity boundary; merged pearl/eye dragon steps; dropped per-item craft/smelting splits.
- Documented suite in `ACTIVITY-SUITE.md`; reports/list CLI show `activity` and `est`/`cap`.

### Next

Superseded by **Pass fix-loop-1** (route harness).