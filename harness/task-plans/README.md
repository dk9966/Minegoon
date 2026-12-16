# Task plans (harness catalog)

Stable format for **per-task** and **per-step** lab runs. Another workstream can own the canonical
step text and done-checks; this repo loads plans from `catalog.yaml`.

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
| `id` | Stable slug (e.g. `cobble`). Used on the CLI: `--step cobble`. |
| `label` | Human title. |
| `expected_sec` | Budget for dashboards (not a hard timeout). |
| `done_match` | Case-insensitive substring matched against Foreman `done` event details on **full** runs. |
| `isolate` | Mini skill run: `count`, `item`, `timeout`, optional `kit` (`item:count` strings), `spot` (`spawn` or `skills`). |

## Coordination with generated plans

When a generated plan lands (e.g. sequential long-task + dragon write-ups):

1. Keep **`id`** values or provide a one-time rename map in PR notes.
2. Prefer **`done_match`** strings that match real `done` log lines from the plugin.
3. Put dragon / nether / end tasks on **`full_dimensions`** so the harness enables those dimensions.

## Default run mode

`task-tests.sh` defaults to **`--mode step`**: every catalog step runs on its own with the head-start `isolate` kit/spot. **Hard cap: 180s** per step test (`TASK_TEST_STEP_CAP_SECONDS`); the harness kills and records `timeout` if hit. Catalog `isolate.timeout` must not exceed the cap — `validate` fails otherwise (split long work into more steps).

Use **`--full`** or **`--mode full`** for occasional end-to-end runs (e.g. diamonds, Ender Dragon). Tasks may set `long_full: true` on `full` so `--mode both` skips the long full run.

## Harness stack (default for `task-tests.sh`)

Each run enables visual review (maps, clips, inefficiency moments, vision review when an API key is set),
helper memory + supervisor in the plugin, and merges `scripts/results/task-tests/failure-memory.sqlite`
into the lane database before trips so the failure index learns across passes.

## Files

- `catalog.yaml` — all tasks.
- `schema.md` — this document.