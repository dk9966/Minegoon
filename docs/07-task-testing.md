# Per-task testing

The **task-tests** harness defaults to **plan steps** (head-start kit, short timeouts, three repeats per step) with the **full lab stack on**:

- Headless spectator recording, block snapshots, inefficiency / time-waster detection, timed sampling, and **vision-model review** of clips (needs `OPENROUTER_API_KEY` or lab `openrouter.api-key`).
- Helper **memory** (landmarks, failure index, chapter summaries) and **supervisor** (stall/loop/hazard advisories) — always active in the lab plugin during `get` trips.
- A **harness failure index** (`scripts/results/task-tests/failure-memory.sqlite`) that learns from trip outcomes across passes and is merged into each lane’s `minegoon.db` before every run so later trips see prior lessons.

Set `VISUAL_REVIEW_SNAPSHOTS_ONLY=1` only when you deliberately want maps/clips without API cost.

**Premium judge** (optional, on top of cheap vision): server detectors and the cheap vision model condense each trip; a **configurable premium model** only reviews **flagged failures** and **top time-wasters**, using a small evidence packet (snapshot text, up to two map frames, job log excerpt, cheap model notes)—not full frame dumps. The judge must **research before deciding**: recall or cite how skilled players / speedrunners do the task (Minecraft Wiki, speedrun guides, reference strats), then return JSON with **research_notes**, **sources**, **root cause**, and a **concrete fix** (harness, route-plans, estimates, or code). It may recommend revising tests without owner sign-off. One **pass-level summary** groups recurring issues and ranks what to fix next (`premium-judge/summary.md`). Judgments are **cached** by evidence hash; a **per-pass USD budget** hard-stops API calls. Cost is logged in `premium-judge/cost.json` and the pass report.

| Variable | Purpose |
|----------|---------|
| `PREMIUM_JUDGE=1` | Enable premium judge after each pass (default off). |
| `PREMIUM_JUDGE_MODEL` | OpenRouter model id (e.g. `anthropic/claude-opus-4.5`, or your org’s premium slug). |
| `PREMIUM_JUDGE_BUDGET_USD` | Hard cap per pass (default `1.50`). |
| `PREMIUM_JUDGE_MAX_JUDGMENTS` | Max trips judged per pass (default `6`). |
| `PREMIUM_JUDGE_MAX_IMAGES` | Key frames sent to the premium model (default `2`). |
| `PREMIUM_JUDGE_SUCCESS_WASTERS=0` | Skip premium on successful trips (only failures). |
| `OPENROUTER_API_KEY` | Same key as cheap vision (required when judge is on). |
| `PREMIUM_JUDGE_API_KEY` | Optional override key for the premium model only. |
| `OPENROUTER_API_URL` | Optional API base (lab `config.yml` url also respected for vision). |

Cache file: `scripts/results/task-tests/premium-judge-cache.json`.

### Plans gate (before any live pass)

Owner sequencing: the **plans agent** merges the final task list and **`expected_sec`** estimates into `catalog.yaml` first. Until `plans_status.ready: true`, `task-tests.sh` / `quick` / agents-1 passes **exit without running trips** (tooling and `validate` still OK). See `docs/08-task-test-fix-loop.md`.

### Autonomous fix loop

After plans are ready, each pass appends a section to **`docs/08-task-test-fix-loop.md`** (pass rates, diagnosed problems with **research citations**, premium judge, fixes applied). The fixing agent also **looks up** wiki / speedrun / reference implementations before changing code or plans (`harness/task-plans/FIX-LOOP-AGENT.md`). Set `FIX_LOOP_CHANGES` before a run to describe what you fixed since the last pass. On agents-1 use `infra/agents/run-task-pass.sh` (see `infra/agents/README.md`). Re-run until step tasks are reliable or you hit a documented wall — only stop for true blockers (keys, agents-1 down). Do not deploy to Apex unless the owner explicitly asks (`AGENTS.md`).

Each step trip starts from **`isolate.setup`** in the catalog (or legacy `kit`, promoted to slots). The lab applies and **verifies** inventory, worn armor, durability, hotbar, vitals, effects, XP, position, dimension, time/weather/**difficulty (easy by default)**, clears pre-existing hostile mobs once, and exploration memory before the clock runs. Hostiles that spawn during the trip are expected; supervisor still advises on nearby threats at low health. Catalog tasks with **`defer`** are excluded from runs (see `ACTIVITY-SUITE.md`). Verification failures are **`bad_setup`**, not helper errors. See `harness/task-plans/README.md`.

**Only isolated plan steps run today** — no full start-to-finish passes (diamonds whole-task, Ender Dragon, etc.). Catalog `full` sections are for future E2E; see `harness/task-plans/README.md`.

**Per-step kill timeout**: `min(expected_sec × 2, 180s)` (`TASK_TEST_TIMEOUT_MULTIPLIER`, `TASK_TEST_MAX_STEP_SECONDS`). `validate` fails if a catalog `isolate.timeout` exceeds that cap. It may **note** enabled steps whose raw 2× estimate exceeds 180s (cap is still 180; tighten `expected_sec` or split only when activity type changes).

**Activity boundaries**: one catalog task ≈ one distinct activity (explore/navigate, mining, combat, trading, farming, build/place, return home). Crafting and smelting are never standalone tests. Full task list with estimates and caps: **`harness/task-plans/ACTIVITY-SUITE.md`**.

Plans live in `harness/task-plans/catalog.yaml`. Keep stable task `id`s when possible (see `harness/task-plans/README.md`).

### Plugin harness milestones (chat)

Some dragon / explore steps are not plain inventory goals. When the helper completes them in survival, the plugin says a single chat line the harness can grep:

| Chat line | When |
|-----------|------|
| `[harness] milestone:nether_fortress` | Nether fortress structure marks are recognised in sight (nether bricks / wart / fence weights). |
| `[harness] milestone:stronghold` | Stronghold structure marks are recognised in sight (portal frames / stone bricks / iron bars). |
| `[harness] milestone:ender_dragon` | The helper earns advancement `minecraft:end/kill_dragon`. |

Each id is emitted **once per lab trip** (`HarnessMarks.beginTrip()` at trip-setup). `scripts/task_testing/goal_check.py` treats route-plan `done` lines for fortress / stronghold / dragon as `done_spec.kind: milestone` and passes when the matching line appears in trip `chat`. Plugin constant: `dev.minegoon.harness.HarnessMarks.PREFIX`.

## Commands

```bash
pip install -r scripts/requirements-task-tests.txt

scripts/task-tests.sh list
scripts/task-tests.sh validate

# Default: all plan steps, 3 repeats each (~few min cap per step)
OPENROUTER_API_KEY=... scripts/task-tests.sh 1

# Subset of tasks (steps only)
scripts/task-tests.sh 2 wooden-pick,iron-ingots

# One step only (most tasks use step id `run`)
scripts/task-tests.sh 3 iron-ingots --step run

# Fast smoke (skill steps, 1 repeat)
scripts/task-tests.sh quick
```

## Results

| Output | Purpose |
|--------|---------|
| `scripts/results/task-tests/pass-<id>/report.md` | This pass: per-task and per-step pass rate, time vs expected, first wrong, top waster |
| `scripts/results/task-tests/pass-<id>/records.json` | Raw trip records |
| `scripts/results/task-tests/history.jsonl` | **Canonical append-only trip log** (full metrics, review findings, artifact paths) |
| `scripts/results/task-tests/progress.sqlite` | Queryable mirror of `history.jsonl` (trips, moments, step timings) |
| `scripts/results/task-tests/progress-export.json` | One-file dashboard feed (regenerated each pass and via `task_tests.py export`) |
| `harness/progress-summary.json` | Small **committed** rollup: pass rate per task, top recurring failures |
| `scripts/results/task-tests/failure-memory.sqlite` | Cross-pass failure index fed into helper memory |
| `scripts/results/task-tests/dashboard.md` | Human-readable rolling summary |

Each JSONL row includes: pass/task/step/mode/repeat, revision, success, seconds, deaths, model calls, expected time, `first_wrong`, `top_waster`, vision cost, `review_findings`, `step_timings`, and `artifacts` with repo-relative paths to `review.json`, maps, and clips.

```bash
scripts/task-tests.sh export          # refresh progress-export.json + harness/progress-summary.json
scripts/task-tests.sh rebuild-index   # rebuild progress.sqlite from history.jsonl
```
| Per-trip `review/` under each task folder | Visual review artifacts (same as long-tasks) |

## World profiles

- `overworld_flat` — current long-task defaults (flat, no nether).
- `full_dimensions` — normal world, nether on, end on (dragon milestones that need structures or dimensions).

**Dragon milestones** are eight standalone tasks in `group: dragon` (`nether-portal`, `nether-fortress`, `blaze-rods`, `piglin-pearls`, `eyes-of-ender`, `stronghold`, `end-portal`, `dragon-fight`). Each has one short step with its own kit, spot, and cap. They start `enabled: false` until the plans workstream fills in real `done_match` lines and lab setup; list with `task-tests.sh list --group dragon --all`, run enabled ones with `task-tests.sh <pass> --group dragon`.

## Cost and time

- **Snapshots-only** (`VISUAL_REVIEW_SNAPSHOTS_ONLY=1`): no API spend; disk for PNGs/clips.
- **Vision**: up to `VISUAL_REVIEW_MAX_VISION_MOMENTS` (default 4) per trip; see `review-cost.json` in long-task style summaries inside each trip’s `review.json`.
- **Quick smoke** (`task-tests.sh quick`): about 2–4 minutes wall time with snapshots only when trips finish or fail fast.
- **Full long catalog** (11 tasks × 3 repeats): similar order of magnitude to one long-task suite pass (tens of minutes to hours depending on success), plus vision if enabled.