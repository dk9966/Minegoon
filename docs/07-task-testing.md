# Per-task testing

The **task-tests** harness defaults to **plan steps** (head-start kit, short timeouts, three repeats per step) with the **full lab stack on**:

- Headless spectator recording, block snapshots, inefficiency / time-waster detection, timed sampling, and **vision-model review** of clips (needs `OPENROUTER_API_KEY` or lab `openrouter.api-key`).
- Helper **memory** (landmarks, failure index, chapter summaries) and **supervisor** (stall/loop/hazard advisories) — always active in the lab plugin during `get` trips.
- A **harness failure index** (`scripts/results/task-tests/failure-memory.sqlite`) that learns from trip outcomes across passes and is merged into each lane’s `minegoon.db` before every run so later trips see prior lessons.

Set `VISUAL_REVIEW_SNAPSHOTS_ONLY=1` only when you deliberately want maps/clips without API cost.

Each step trip starts from **`isolate.setup`** in the catalog (or legacy `kit`, promoted to slots). The lab applies and **verifies** inventory, worn armor, durability, hotbar, vitals, effects, XP, position, dimension, time/weather, and exploration memory before the clock runs. Verification failures are **`bad_setup`**, not helper errors. See `harness/task-plans/README.md`.

**Only isolated plan steps run today** — no full start-to-finish passes (diamonds whole-task, Ender Dragon, etc.). Catalog `full` sections are for future E2E; see `harness/task-plans/README.md`.

**Hard cap per step** (enforced kill + `timeout` outcome): **180s** (`TASK_TEST_STEP_CAP_SECONDS`). `task-tests.sh validate` **fails** if any step `isolate.timeout` exceeds the cap (split the step in YAML). Validate may **note** full-block catalog timeouts that exceed the future full cap (`TASK_TEST_FULL_CAP_SECONDS`, 900s) — those runs are not executed yet.

Plans live in `harness/task-plans/catalog.yaml`. Another agent can replace step text and `done_match` strings there; keep stable `id` fields when possible (see `harness/task-plans/README.md`).

## Commands

```bash
pip install -r scripts/requirements-task-tests.txt

scripts/task-tests.sh list
scripts/task-tests.sh validate

# Default: all plan steps, 3 repeats each (~few min cap per step)
OPENROUTER_API_KEY=... scripts/task-tests.sh 1

# Subset of tasks (steps only)
scripts/task-tests.sh 2 stone-pick,iron

# One step only
scripts/task-tests.sh 3 stone-pick --step cobble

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