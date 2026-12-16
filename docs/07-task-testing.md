# Per-task testing

The **task-tests** harness runs any catalog task three times (configurable) with **visual review always on**, and can run **one plan step** in isolation with a head-start kit and spot (like the skills suite).

Plans live in `harness/task-plans/catalog.yaml`. Another agent can replace step text and `done_match` strings there; keep stable `id` fields when possible (see `harness/task-plans/README.md`).

## Commands

```bash
pip install -r scripts/requirements-task-tests.txt

scripts/task-tests.sh list
scripts/task-tests.sh validate

# Full pass on all long-suite tasks (3 repeats each, vision on)
VISUAL_REVIEW_SNAPSHOTS_ONLY=1 scripts/task-tests.sh 1

# Subset
scripts/task-tests.sh 2 stone-pick,iron --mode full

# One step only (3 repeats)
scripts/task-tests.sh 3 stone-pick --mode step --step cobble

# Fast smoke (skill-stone + skill-bedrock, snapshots only, 1 repeat)
scripts/task-tests.sh quick
```

## Results

| Output | Purpose |
|--------|---------|
| `scripts/results/task-tests/pass-<id>/report.md` | This pass: per-task and per-step pass rate, time vs expected, first wrong, top waster |
| `scripts/results/task-tests/pass-<id>/records.json` | Raw trip records |
| `scripts/results/task-tests/history.jsonl` | Append-only log across passes |
| `scripts/results/task-tests/dashboard.md` | Rolling pass rates and median times |
| Per-trip `review/` under each task folder | Visual review artifacts (same as long-tasks) |

## World profiles

- `overworld_flat` — current long-task defaults (flat, no nether).
- `full_dimensions` — normal world, nether on, end on (for future **ender-dragon** plan; placeholder is `enabled: false` until the sequential dragon plan merges).

## Cost and time

- **Snapshots-only** (`VISUAL_REVIEW_SNAPSHOTS_ONLY=1`): no API spend; disk for PNGs/clips.
- **Vision**: up to `VISUAL_REVIEW_MAX_VISION_MOMENTS` (default 4) per trip; see `review-cost.json` in long-task style summaries inside each trip’s `review.json`.
- **Quick smoke** (`task-tests.sh quick`): about 2–4 minutes wall time with snapshots only when trips finish or fail fast.
- **Full long catalog** (11 tasks × 3 repeats): similar order of magnitude to one long-task suite pass (tens of minutes to hours depending on success), plus vision if enabled.