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