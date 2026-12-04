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

## Next: phase 1, scenes

- Scenario files in `lab/scenarios/*.yaml`, site queries run once per template and cached, base recipes, probes, and a solvability check.
- 20 scenarios from catalog tasks marked "In the tools", on 3 seeds.
