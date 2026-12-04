# 07 Test loop

The plan is a driving school with a dashcam. The helper takes real tasks in
real places in the seed world. A recorder in the plugin writes down every move
as game data. Code checks the result and scores how the trip went. A model looks
only at the moments the code flagged. Each failure is kept as a small course
that can be replayed, and a coding agent fixes the most common failure. A fix is
kept only when no older course or sector gets worse.

This file says what is built, how to use it, and what comes next. It is updated
at the end of each phase.

## Where things are

| Path | What |
|---|---|
| `server/src/main/java/dev/minegoon/lab/` | The plugin side: recorder, trace, courses, survey, site finder, the `lab` command |
| `scripts/lab/` | The harness side, run as `python3 -m lab` from `scripts/` or through `scripts/test-loop.sh` |
| `lab/` | Data the loop reads and grows: scenarios, bases, limits, failure list, kept courses, labels, journal |

## Phase 0: the recorder (done)

### Trace format

With `lab: true`, `/minegoon [lane <world>] lab trace start <id>` starts a
trace at `plugins/Minegoon/<lane>/traces/<id>.jsonl`. `lab trace stop` ends it.
Starting a trace also empties that lane's `snaps/` folder.

Each line is one JSON object. `t` is the server tick. Event lines also carry
`ms` (wall clock) and `k` (kind).

| Kind | Written | Fields |
|---|---|---|
| `pose` | each tick it changed, and at least once a second | `p` [x,y,z], `r` [yaw,pitch], `v` velocity, `f` flags, `in` [forward, strafe, keys] while the legs are driven |
| `vitals` | once a second, when changed | `hp`, `food` |
| `inv` | once a second, when changed | `items` {item: count} |
| `near` | once a second, when changed | `mobs` [[type, id, x, y, z]] within 32 blocks |
| `area` | every 5 s when changed, on trouble, on death | `o` origin, `n` [15,5,15], `pal` palette, `cells` 5 layers, x fastest then z |
| `walk` / `walked` | a walk starts / ends | `from`, `focus`, `estimate` / `reached`, `at` |
| `route` | a leg is planned | `from`, `found`, `complete`, `cost`, `millis`, `cells` (x,y,z flattened) |
| `step` | the route passes a new step | `i`, `m` move, `to` |
| `setback` | a leg ends no closer | `n`, `left`, `closest` |
| `route_failed` | the executor gives up a step | `why` (off_route, too_long, nothing_to_climb, cannot_open, cannot_clear, cannot_place, dig_refused), `detail` |
| `untrusted` | a cell is marked flaky | `at` |
| `break` / `guarded` / `place` | a block broken, refused by the guard, placed | `b`, `at` |
| `pickup`, `hurt`, `death`, `eat`, `say` | as named | item and count; cause, by, dmg, hp; cause, at; item; text |
| `log` | the job log writes a line | `kind`, `detail` |
| `model` | a model call ends | `size`, `role`, `what`, `answered` (first 400 characters), `tokens`, `cost` |
| `trouble` | walk gave up, stalled, gave up a task, died | `why`, `about` |
| `snap` | the ground was kept | `id`, `why` |

Flags: `g` on the ground, `w` in water, `u` head under water, `l` in lava, `c`
on a ladder or vine, `b` walked into a wall. Keys: `j` jump, `s` sprint, `n`
sneak.

Blocks are not written every tick. The lane world starts from a known copy,
so that copy plus the breaks and places rebuilds it. The `area` slices are there
for readers who do not have the world at hand.

### Other lab commands

All are under `/minegoon [lane <world>] lab`. Slow answers go to the lane's
`results.jsonl`, the same file the harness already waits on.

- `snap [why]` keeps the 48-block cube around the helper as `snaps/<trace>-<tick>.nbt` and `.json` (spot, health, food, items, seed). A trouble does the same by itself, at most once a minute.
- `course <id>` places a kept course from `plugins/Minegoon/courses/` back at its own coordinates and puts the helper back on its spot, with its items, health and food.
- `measure x y z x y z` runs the helper's own route search, given 3 seconds a leg, and writes `{"measure": {complete, ticks, blocks, legs}}`. It is the shortest walk to compare a trip with.
- `sites <file>` reads a site query (JSON, from the plugin folder) and writes `{"sites": {id, found: [{at, distance, counts}]}}`. See phase 1.

### Harness side

- `scripts/lab/trace.py` reads a trace. A tick with no pose holds the one before.
- `scripts/lab/render.py` writes `<id>-map.svg` (top-down: path, water, planned routes, wall bumps, breaks, places, troubles, ground colours from the area slices), `<id>-side.svg` (height against distance walked) and `<id>-story.txt`.
- `python3 -m lab show <trace> [out]` prints the story and writes the pictures.
- `scripts/lab/rcon.py` talks RCON over a socket. Set `LAB_RCON=host:port:password` and `long_tasks.py` uses it in place of `docker exec`, so a lab can run as a plain Paper process.

### What the first real trace showed

A traced lane walk from spawn to 60 -20 (96 blocks) took 882 ticks. The survey
found 735 ticks, so time efficiency was 0.83. The map showed the reason: the
goal sat in a lake, and the helper swam 55 blocks. Two more findings came out of
the first traces and are fixed:

- A `get` from the console had no owner. The desk's `player_gear` tool then failed with "UUID id cannot be null", and the helper stood still. The tool now refuses with a reason.
- A walk that arrived wrote no `walked` event.

## Phase 1: scenes (done)

A scene is a catalog task set in a real place: a player's base on a seed world,
with what the task needs out in the land around it, never inside the base.

### Files

- `lab/catalog.yaml`: all 143 tasks from the catalog, each with its sector, grade (quick, errand, project) and hands (tools, pieces, later).
- `lab/bases/*.yaml`: a player's base as `fill` and `setblock` steps relative to its spot, a protected `box`, the helper's `start` at the door, and `chests` with what the player keeps in them. `oak-house` keeps 32 oak logs and bread; `stone-hut` keeps cobblestone, coal, iron and has a furnace and crafting table. Bases are recipes, not structure files, so they read and review as text.
- `lab/scenarios/*.yaml`: 20 scenarios, all from tasks marked "tools". Each names its `catalog` task, the `ask` (`get`, `say` or `spar`), the `base`, a `kit`, the `time`, a `probe` (what done means, read by the harness: `holds` counts, `impossible`, or `won`), a `limit` in seconds, and a `site` query. `python3 -m lab check` loads them all and says what is wrong.

A site query lists `needs`: blocks by id or `#tag`, or biome columns, with how
many (`at_least`), in a ring (`near`, `far`), how many may sit inside the base
(`inside_at_most`), and a height `band`. One need is the `target`, which the
solvability check must reach. The base spot itself must be flat, dry and out of
the `avoid_biomes`.

### Seeds

The suite runs on `minegoon`, `goon-2` and `goon-3` (`scenes.SEEDS`). A seed's
world is booted once and kept as `infra/lab/template[-<seed>]/world`. With
Docker that is `ensure_template`, as before. Without Docker,
`long_tasks.bare_template` boots a plugin-free copy of the bare server on a
spare port (`LAB_JAVA` names the java); it takes about 12 seconds a seed. Held-out
seeds for the fix loop are kept apart, in `lab/loop.yaml`.

### Sites and solvability

`lab sites <file>` in the plugin scans a seed's world around a centre, in rings
by chunk, loading chunks in batches with plugin tickets and reading them on
virtual threads. It answers with up to `pick` spots at least 64 blocks apart,
the counts found, and the nearest block of each need. Chunk generation is
deterministic, so the answers are cached per seed in `infra/lab/sites/<seed>.json`,
keyed by a hash of the query; the first search on a seed takes about a minute.

For each spot, `lab measure ... reach` runs the helper's own route search from
the door to the target's nearest block on the untouched world. A spot with no
route is not used, and a scenario with no usable spot on a seed is recorded as
`skipped`, not as the helper's failure. The route's ticks and blocks are the
best walk the trip is compared with.

### A trip

`python3 -m lab run [scenario...] [--seed s] [--repeats n] [--name dir]`:

1. Put the lane's world back from its seed's template, unless nothing has touched it.
2. Stage: reset the helper, stamp the base, protect it, put the helper at the door with its spawnpoint there, hand the kit, set the time and weather.
3. Read the chests, start the trace, send the ask.
4. Wait for the task's result line, polling every 3 seconds and reading TPS every 30. At the limit, stop the lane's work and record a timeout.
5. Stop the trace, read the inventory and chests again, and write `<id>.json` (everything the critic needs), `<id>.jsonl.gz`, and the trip's snaps.

A trip that the harness itself could not run is recorded with status `harness`.
Trip ids are `<scenario>-<seed>-s<site>-r<repeat>`, and repeats move through a
seed's sites in turn.

Running without Docker: start Paper with the plugin and `lab: true`, then
`LAB_RCON=127.0.0.1:25575:<password> LAB_DATA=<server folder> LAB_LANES=run_a python3 -m lab run ...`.

### What the first scenario trip showed

`chop-oak-64` on `minegoon`, from the oak house at -128 64 -32. The site search
found 3 spots, 2 with a route. The helper got 44 logs in 600 seconds and timed
out. The trace shows why: it climbed vines and leaves into a jungle canopy, got
setbacks, gave up walks at the same height again and again (39 setbacks in all),
and spent minutes there. This is the vine and canopy pattern from passes 12 to
30 in `docs/05-long-tasks.md`, now caught by the harness on its own. It did not
touch the player's 32 logs or the house.

Two harness bugs it showed are fixed: the TPS reader took the `§6` colour code
digits for numbers and read 15 for a server at 20, and pages read the ask as a
mapping when the record holds it as text.

## Phase 2: the critic (done)

### Gates, metrics, moments

`scripts/lab/critic.py` grades one trip from its record and trace.

Gates, any of which fails the trip: the probe, finished in time, alive, the
base intact (no `break` inside `base_box`), the chests not emptied. A server
under 18 TPS, or a trip the harness could not run, counts against the setup and
is left out of the pass rate.

Metrics, each with a limit in `lab/limits.yaml`:

| Metric | How |
|---|---|
| `path_efficiency` | best route's blocks over blocks walked until the first target pickup (SPL style; 0 when none was picked up) |
| `time_efficiency` | the same, in ticks |
| `stuck_seconds` | ticks pressing to move for 3 s while moving under a block |
| `loops_per_minute` | column changes A, B, A per minute of moving |
| `bumps_per_minute` | rising edges of pressing into a wall, not while climbing |
| `jumps_per_block` | jumps over horizontal blocks walked |
| `turn_spikes_per_minute` | over 60 degrees of turn in one tick while moving |
| `replans_per_minute` | `route` events |
| `setbacks`, `repeated_failures` | legs that got no closer; the same failure in the same spot again |
| `idle_seconds` | 10 s or more with no move pressed and nothing done |
| `water_seconds`, `falls`, `damage`, `deaths` | as named; a fall is a landing 4 or more below the last ground, out of water |
| `model_calls_per_minute`, `model_cost` | from `model` events |

A flagged moment is a stretch worth a closer look: stuck 5 s, 4 loops or 6
bumps in 10 s, a fall, 20 s idle, 15 s in water, a death, a trouble, a failed
move, or the worst 20 s of a rate metric over its limit. Moments get 6 s of
lead-up, overlapping ones merge up to 30 s, and the 6 most serious are kept.

`python3 -m lab calibrate <runs>` rewrites the limits from the passing trips:
the 90th percentile times 1.25 for a maximum, the 10th over 1.25 for a minimum,
never under a metric's `floor`, and only with 5 or more good values. The first
limits are hand-set and loose.

### Pages and the judge

`scripts/lab/pages.py` writes each moment as `pages/<trip>-m<n>.txt` and a map
`.svg`: the task, why it was flagged, the body every half second (position,
facing, flags, what the legs were told), what happened, and four 15 by 15 block
slices around the helper with a letter key. This is the cheap stand-in for
video: every block and every move as text.

`scripts/lab/judge.py` asks three questions per page, one call each, in a
strict JSON schema through OpenRouter's structured outputs: which failure on
`lab/taxonomy.yaml` (or `unknown`, or `fine`), the first mistake and its time,
and which part is to blame. An answer of `fine` skips the other two. Answers are
cached in `scripts/results/test-loop/judge-cache.json` by model, question and
page. The model is `LAB_JUDGE_MODEL`, by default the desk model,
`google/gemini-4-hydrogen`. On the oak trip it put 5 of 6 moments in
`canopy_trap`, blamed the body, for $0.38 in 18 calls.

`lab/taxonomy.yaml` names the parts (the blame list from `docs/04`) and the
known failures (from `docs/05` and the lab), each with the part that usually
owns it and how it looks in a trace.

### Grading a run

`python3 -m lab grade <run> [--judge]` writes `verdicts.json` and `report.md`:
per sector, the pass rate with its 95% Wilson range, how far failed trips got
(quarter stages), median seconds and model cost of passing trips, trips over a
limit, and trips left out; then every trip with its failed gates, limits and
moments, and the judge's failure groups, largest first.

### Calibrating the judge

The judge's blame is not used until it agrees with the user.

1. `python3 -m lab labels <runs>` copies flagged pages and maps into `lab/labels/pages/` and adds blank entries to `lab/labels/labels.yaml`, mixing kinds, up to 30.
2. The user reads each page and map and fills in `pattern` and `part`.
3. `python3 -m lab trust` asks the judge about every labelled page and writes `lab/labels/trust.yaml`: agreement and Cohen's kappa for both answers, and the disagreements. The judge is trusted with 30 labels, a pattern kappa of 0.6 and part agreement of 0.75.

Until then the fix loop uses the judge's patterns only to group failures.

## Next: phase 3, courses

- Promote kept snaps into `lab/courses/` with the trip slice that made them.
- `course play`: place the course, put the helper back, rerun the step that failed, and grade it with the same critic.
- A course suite that runs every course in about a minute each.
