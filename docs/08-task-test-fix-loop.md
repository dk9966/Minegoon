# Task test fix loop

Autonomous loop: **short step tests** (hard caps, no full Ender Dragon E2E) → cheap vision/detectors →
**premium judge** (condensed evidence, budget cap) → **this log** → code/plan/harness fixes → retest.

Runs belong on **agents-1** when reachable (`infra/agents/run-task-pass.sh`). Cloud agents without SSH/Tailscale to that host commit harness changes here and mark passes **pending agents-1**.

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

1. On agents-1: `OPENROUTER_API_KEY=… PREMIUM_JUDGE=1 infra/agents/run-task-pass.sh fix-loop-1 quick`
2. Read premium judge + this doc → patch planner/harness/plans → set `FIX_LOOP_CHANGES` → `fix-loop-2` retest.
3. Deploy plugin jar to Apex after Java changes (`AGENTS.md`). **Done:** merged branch `apex/live-fix-loop-8d44` deploy `5d6fe7a` (trip-setup + route/live stack) — **restart Apex** from the panel to load the jar.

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

Same as fix-loop-0 — run **fix-loop-1** `quick` on agents-1 when SSH works.