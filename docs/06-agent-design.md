# The Agent, Redesigned: More Decisions, Better Eyes, Still Cents

Written November 29, 2026. Builds on `02-how-we-make-it-better.md` and the agent loop in `04-mvp-plan.md`. It answers one question: how should the helper be designed so it can build things (houses, structures, mob farms, redstone machines), get materials (diamonds, wood), and stay alive, with good results and a small model bill?

Nothing in the code changed with this doc. It is the plan for the next phases.

Updated November 30, 2026: the architect runs on the same middle model as the foreman, and a new section 3 and phase L cover the land, where most failures come from.

---

## The short story

The helper has good hands and almost no say in how they are used.

Today a model speaks about once every 14 minutes. In the one diamond armor run that finished, it made 8 calls in 109 minutes. Each call picks one of ten tools, and the only tool that gathers anything is `get_items`, which then runs for many minutes on its own. Every real choice inside those minutes (which cave to try, whether to go back up for sticks, what to do when night falls, when to stop looking here and look somewhere else) is made by hand-written rules. When those rules are wrong for the spot the helper is in, nobody is asked, and the model could not help anyway: it cannot see the land and has no tool to say "go to that ravine" or "dig down here". That is why it looks stupid. It is not under-thinking because a model is weak. It is under-thinking because the model is not in the room when the decisions are made.

The earlier agents had the opposite problem. Mine AI MCP asked a top model before every single action and made it reread the whole run every time. That was about $93 for four hours, and 88% of it was rereading.

The fix sits between the two. Think of a building site:

- **The crew** are skills: routines that run for a few minutes and do one job, such as "walk there", "mine that vein", "build this wall". They are code. They report honestly what happened and what they noticed on the way.
- **The foreman** is a middle-priced model. He is called when something needs deciding: a skill ended, night is coming, the pickaxe is nearly gone, something useful came into view, nothing has moved for a while. He gets one page: the goal, what is done, what just happened, and what is in sight. He picks the next skill or two. That is 15 to 30 calls per hour of work, each a fraction of a cent to one cent.
- **The architect** is a role, not a bigger model. He is the same middle model with a different page and a longer answer, called a handful of times per job: to break a big request into milestones the game can check, to design a building, and when the foreman is stuck. Little in Minecraft is hard to think through. It just has a lot of detail, and the detail (recipes, heights, what a farm needs) lives in code and in the knowledge file, not in the model's head.
- **Instincts** stay code and run every tick: eating, running from mobs, fighting what keeps up, getting out of water and lava. No model is fast enough for those, and none is needed.

The hardest part is not the thinking. It is the land. The same order, "walk to the ravine", meets different ground every time: a river in the way, vines, gravel with water behind it, a cave that ends. No list of situations will ever be complete, so the design does not try to write one. New ground is handled by one general route search, never by a special case in a job. When the ground forces a real choice, code works out the ways through and the foreman picks one. Every time the ground beats the helper, the ground is saved and becomes a test course that runs in a minute.

Building works the same way. The architect never types out blocks. He describes the building with shapes (walls, floors, roofs, towers), code turns that into an exact blueprint, checks it can be built in survival, and counts the materials. The crew then gathers and places it block by block with no model call per block, compares the result to the blueprint, and repairs the difference. Things that have to *work* (an iron farm, a redstone door) come from a small library of designs known to work, and each is tested by running it in the real game before it counts as done.

For a two-hour job this comes to about 50 foreman decisions and 3 architect calls: roughly 5 to 65 cents, depending on the model. The rule that keeps it cheap is simple. No model ever reads a growing transcript. Every call gets a fresh page of a few thousand tokens.

---

## What is wrong today, from the code and the runs

| # | Problem | Evidence |
|---|---|---|
| 1 | **One decision every 14 minutes.** | Armor try 1: 1 planner call and 7 desk calls in 6,545 s. The grok-4.7 pass: 2 turns in 1,132 s for the strip mine, 2 turns in 414 s for wool (`05-long-tasks.md`). |
| 2 | **The model has no hands.** | `MissionTools` offers `get_items`, `bring_back`, `give`, `come_to`, `sleep`, `fight`, `plan_preview`, `look_around`, `inventory`, `say`. Nothing walks to a place, digs at a spot, places a block, or opens a chest. In armor tries 17 and 19 the iron search walked the surface for over 20 minutes. No tool call could have changed that. |
| 3 | **The model has no eyes.** | `Senses.look` reports biome names, structure names, creature counts, and the nearest block of a named type. `Vision` already finds cave mouths, shafts, cliffs, peaks, and the horizon. None of it reaches a model. The advisor gets less: the thing, a height, and biome names, and may only reorder six search moves. |
| 4 | **The plan is prose nobody runs.** | The planner writes stages with `where`, `do`, `watch_for`, and `if_then`. `Mission.Plan` keeps them as a list of strings for chat. Only `done_when` is ever checked. An "if night falls" line cannot change what `Foreman.shelter` does. |
| 5 | **The strong model is called at the wrong moments.** | `Mission.needsPlanner` sends every turn after a failure or a note to the planner, which then chooses among the same few tools. The fallback for every role, the cheap ones included, is `anthropic/claude-opus-5.5`. |
| 6 | **Judgment keeps being written as code.** | `Foreman` is 1,202 lines, `Prospector` 731, `Fighter` 826. The two unmerged branches (`situational-notices`, `hunt-tool-and-cave-shape`) add about 1,600 more, including one special question to a model about iron golems. About thirty lab passes each fixed the last failure and met the next one. From empty hands, 0 of 6 armor tries reached iron. |
| 7 | **Nothing builds.** | `Placer` puts down throwaway blocks for bridges and a crafting table beside the helper. There is no blueprint, no chest use, and no step for placing a chosen block at a chosen spot. |
| 8 | **Small waste in the config.** | The desk model, `google/gemini-3.8-flash`, costs $0.83 in and $4.12 out per million tokens. `anthropic/claude-haiku-5.5` and `openai/gpt-6-luna` cost $0.10 and $0.50. Prompt caching is not switched on. No call records why it chose what it chose. |

Two honest notes on this list.

First, many failures in the passes are body bugs: vines, water behind gravel, a step that never finishes. No model fixes a body that cannot climb a vine, and that work goes on. An independent four-week study published this week found the same order of things: fixing the tools took a small model from 3 of 9 to 8 of 9, and after that what was left was judgment, where the cheap model met a hard goal in 15 of 30 runs and a middle model, on nearly the same tools, in 20 of 20 (Jamal, in Sources).

Second, the design in `02-how-we-make-it-better.md` already said most of this: a foreman with a short briefing who picks playbooks, an architect called rarely, a notebook, an inspector. What got built drifted from it in one way that matters. The model foreman got only whole-job tools, and the Java class `Foreman` took over the judgment. This doc moves the judgment back.

---

## How the pieces fit

```mermaid
flowchart TB
  you[You, in chat]
  desk[Desk: small model, one call per sentence]
  architect[Architect: same middle model, a few calls per job]
  notebook[(Site notebook in SQLite: goal, milestones, orders, places, chests, blueprints, lessons)]
  foreman[Foreman: middle model, one call per decision]
  rules[Rules: today's Foreman code, the default answer and the fallback]
  skills[Skills: minutes-long routines with receipts]
  reflex[Reflexes and fighter: every tick, no model]
  inspector[Inspector: game checks]
  game[Paper 26.3 world]

  you --> desk
  desk --> architect
  desk --> notebook
  architect --> notebook
  notebook --> foreman
  rules -. default .-> foreman
  foreman --> skills
  skills --> game
  reflex --> game
  game --> inspector
  inspector --> notebook
  skills -- receipt or notice --> foreman
  foreman -- stuck --> architect
```

One job, start to end, for "build me a small house by the lake and put a chest of iron in it":

1. The desk reads the sentence and starts a mission. One small call.
2. The architect writes milestones the game can check: design approved, materials stocked in a chest at the site, house built to at least 98% of the blueprint, 16 iron ingots in the chest inside. He also writes the house as shapes. Code compiles it, checks it, counts the materials, and shows you a ghost of it at the site. You say "looks good".
3. The foreman takes over. The page in front of him says what is missing and what is in sight. He picks: chop the oaks 30 blocks north, then mine the stone on the cliff to the east. Each skill runs for minutes with no model.
4. Dusk comes while the helper is at the cliff. That is a notice. The rules' default is "sleep". The foreman sees a bed in the pack and the site 40 blocks away, and takes the default.
5. The build skill places the house layer by layer. No calls. A creeper blows a hole in the wall. The comparison with the blueprint shows 31 blocks missing, and the repair skill puts them back.
6. For the iron, the foreman sees a ravine in the notebook from the stone trip, goes there, and mines what shows on its walls.
7. The inspector checks every milestone against the game. Only then is the mission done.

---

## Zoom in

### 1. Four speeds of thinking

Each kind of decision goes to whoever has the information and the speed for it.

| How often | Who | Decides | Model calls |
|---|---|---|---|
| Every tick | Reflexes, fighter, path executor | Eat, run, block, swim up, where the next foot goes | None |
| Seconds to minutes | A skill | How to do one bounded job: this walk, this vein, this wall | None |
| Every few minutes, and when something happens | Foreman | What to do next, where, whether to carry on or turn back | One middle-model call, 15 to 30 per hour of work |
| A few times per job | Architect | What the job is made of, what a building looks like, what to do when the foreman is stuck | One middle-model call with a longer answer |

The test for "should a model decide this" is three questions. Does code get it right every time (recipes, routes, block order)? Then code. Does it need an answer in under ten seconds (a creeper)? Then code. Would the answer change what the helper does next? If not, do not ask.

### 2. Skills: the foreman's hands

A skill does one thing, has a budget in minutes or blocks, can be interrupted, and ends with a receipt: what the game shows happened, plus what it noticed on the way ("reached y=41, saw a ravine to the north-east, 6 coal ore on the wall"). Most of these exist inside `get_items` already and need to be offered on their own.

| Group | Skills | Built on |
|---|---|---|
| Moving and looking | `go_to(place)`, `explore(toward, look_for, budget)`, `descend(to_y, by cave or stairs)`, `come_up(to)` | `Mover`, `Prospector`'s moves, `Tunneler` |
| Getting | `mine(block, count)`, `tunnel(y, length)`, `hunt(animal, count)`, `grow(crop)`, `fill(bucket)` | `Gatherer`, `Farmer`, `Filler` |
| Making | `make(item, count)`: crafts and smelts from what is held or in a chest in reach, and says exactly which raw things are missing | `Planner`, `Crafter` |
| The standard way | `get_items(item, count)`: the whole chain as it runs today | `Foreman`'s task loop |
| Keeping | `stash(chest, items)`, `take(chest, items)`, `make_camp()` (bed, chest, torches, and the respawn point), `eat`, `sleep`, `shelter`, `equip` | New: chest use. The rest exists |
| Building | `prepare_site(blueprint)`, `build(section)`, `repair(section)`, `place(block, at)`, `test(machine)` | New |
| Control | `set_orders(...)`, `mark(name)`, `note(text)`, `ask_architect(question)`, `say`, `finish`, `give_up` | `MissionRunner` |

A place is a handle from the page, such as `ravine#1` or `camp`, so the foreman never does arithmetic on coordinates. A decision may queue up to three skills. They run in order and stop at the first that fails or raises a notice. Each decision carries one sentence of why, which goes in the log. Every skill gets a lab test before it is offered, as the agent loop phase already requires.

### 3. The land: where the hard part is

Most choices in Minecraft are easy once you can see. What makes the helper fail is the ground. In `05-long-tasks.md` the failures that ended runs were almost all of this kind: vines, canopies and giant trees, gravel with water behind it, the same dig planned again and again, 20 minutes of surface with no way down. A smarter model fixes none of these, and a longer list of if-thens never ends. Three rules instead.

**Rule 1: new ground goes into the route search, never into a job.** The path finder already works the way a general answer should. It has eleven kinds of move (walk, diagonal, swim, step up, step down, drop, pillar, climb up, climb down, dig down, jump a gap), each with a cost measured from vanilla's speeds, and one search that combines them. A river, a cliff, and a pit are not three cases. They are the same search on different blocks. So when some ground beats the helper, the fix goes in one of four places, in this order:

| Where | Example |
|---|---|
| A move is missing | Seal a fluid: place a block against water or lava before opening the cell next to it |
| A cost is wrong | Vines priced like walking, when a climb is slow and goes wrong more often |
| A safety check is wrong | Gravel is safe to open only when no fluid touches the cell behind it |
| The executor drives a move badly | The vine centring fixes in `05-long-tasks.md` |

A rule inside a job or a trip, of the kind "when gathering in a jungle, do this first", is the pattern to stop. Such a rule fixes one case and has to be found again for the next. A move or a cost fixes every route that needs it.

**Rule 2: code works out the ways through, and the foreman picks one.** Models are poor at geometry from coordinates and good at weighing choices put in words. When the ground forces a real choice, such as a lake between the helper and the target, no cave in sight, or a ravine between the site and home, the skill does not guess and does not keep retrying. It ends, and its receipt lists the ways through:

```
EVENT    go_to(ravine#1) stopped: water 34 blocks wide to the north-east
WAYS     around   north shore, 310 blocks, about 1.5 min
         bridge   34 cobblestone (have 38), about 1 min
         swim     34 blocks, dusk in 2 min, drowned seen here before
         under    tunnel at y=50, about 60 stone, 1 stone pickaxe of wear
DEFAULT  rules would: around
```

The ways are the same route search run three or four times with different allowances: no placing, placing allowed, no swimming, digging allowed. Each run that finds a route is a way, and its cost comes from the search. No code knows about lakes. "No cave in sight" ends the same way, with ways such as cutting stairs here (about 70 blocks, 4 minutes, one pickaxe), going toward the mountains in sight, or trying `cave#1` again.

The choice between ways is real judgment. It depends on the goal, the pack, the time of day, and what was seen before, which is exactly what is on the foreman's page. Over time a lesson records which way paid off where ("jungle rivers: bridge beat around, 3 times").

**Rule 3: every time the ground wins, keep the ground.** When a skill fails or stalls, it saves the blocks around the helper as a structure file (Paper's `Structure.fill`, up to 48 by 48 by 48 blocks) together with the body's spot, health, pack, the target, and what was tried. That snapshot is a course. The lab pastes it into an empty flat world with `Structure.place`, puts the helper on the same spot with the same pack, and runs the same skill. That takes about a minute, against a 30-minute trip on a seed that may never show that ground again.

- **Courses only grow.** A fix counts when its course passes and every older course still passes. The five hand-built courses (trek, climb, pit, ravine, gap) are this idea done by hand. Saving every failure makes it automatic and grows the set to hundreds.
- **Variants.** For a kind of ground that keeps coming back, code makes versions of it: a river from 3 to 40 wide, a cliff from 3 to 30 high, gravel over water at several depths. A fix is then tested on the kind of ground, not on one copy.
- **A survey finds new ground.** Drop the helper at 100 random spots across a few seeds and send it 300 blocks toward a random target, by day and by night, on the surface and underground. The score is stalls per kilometre and minutes lost per stall, and every stall is saved as a course. The long tail becomes a list you can count and shrink.
- **People or a coding agent write the fixes.** They work offline, with the course as the test. The model in the game never writes moves.

This is where most of the quality comes from. The models decide what to do. The route search, the courses, and the survey decide whether the helper can do it on the ground it meets.

### 4. When the foreman is called

Not on a timer, and not before every action. He is called when one of these happens:

- A skill ended: done, failed with a reason, or out of budget.
- A notice during a skill: dusk is a few minutes off, health is low after a getaway, food is low, the last tool of a kind is nearly worn out, the pack is nearly full, something a later milestone needs is in sight, the same mob group has been run from twice, nothing has moved for some minutes, the helper died, the server restarted, you said something.

Every call comes with the rules' own answer as the default ("rules would: sleep in the bed"). The foreman can take it in a few tokens or do something else. If the model cannot be reached or the mission is over budget, the default is what happens. That is the whole fallback.

Three guards keep this from turning into a call per minute. The same kind of notice is raised again only when something about it changed. There is a cap on foreman calls per hour (40 to start), and past it the defaults rule. A call with the same arguments that failed twice the same way is refused, and the foreman must pick something else or ask the architect.

While a call is out, the reflexes keep running, since they tick on the server thread. A notice that does not block the work, such as dusk, lets the current skill carry on until the answer arrives.

### 5. What the foreman sees

One page, built fresh from the notebook for every call. Ordered so the parts that do not change come first, which is also what prompt caching needs.

```
EVENT    explore(toward=cave#2, look_for=iron_ore) ran out of budget after 4 min. No iron ore seen.
DEFAULT  rules would: explore toward unseen ground to the north.
GOAL     a full set of diamond armor, for Daniel
MILESTONES
  [x] stone tools      stone_pickaxe 2, stone_axe 1
  [ ] iron kit         iron_ingot 0 of 11
  [ ] 24 diamonds      diamond 0 of 24
  [ ] the four pieces  0 of 4
ORDERS   night: head underground. monsters: run. come back when: pack full. eat below 14.
LOG      12 earlier decisions: 9 ok, 3 failed
  41m  explore(cave#1)   reached y=58, dead end
  45m  explore(cave#2)   out of budget at y=61, no ore
NOW      y=61, in a cave under jungle. health 17, food 12. day, dusk in 3 min. no monsters near.
PACK     stone_pickaxe x2 (61%, 100%), stone_axe, cooked_beef 4, cobblestone 38, oak_log 6, torch 0
SEEN     ravine#1   180 blocks NE, floor near y=-20, lava at the bottom
         cliff#3    60 blocks E, bare stone 20 high
         mountains  300 blocks N, up to y=140
         ore#7      coal_ore x6, 12 blocks away
PLACES   home 210 blocks S. camp: none. cave#1: dead end. cave#2: here.
LESSON   iron_ore: ravine walls beat cave mouths in jungle (2 wins, 0 misses)
```

A sensible answer here is "mine `ore#7` for torches, then go to `ravine#1` and descend". The rules would have walked north.

How the page is made:

- **The scene** (`SEEN`) is `Vision`'s existing output put into words with handles: openings with depth, cliffs, peaks, water, lava, structures, animals, and exposed blocks the milestones care about. It only lists what the helper could see. The fair-sight rule in `05-perception-and-exploration.md` holds.
- **Places and chests** come from the notebook: named spots with distance and direction, and what each chest held when last opened. This is the sightings table that doc describes, and it survives deaths and restarts.
- **The log** is one short line per decision. Older lines are folded into counts by code, in blocks of twenty, not one at a time, so the start of the page stays the same between calls and stays cached.
- **Milestone ticks** are worked out by the inspector each time, so the page shows what is true now, not what a plan hoped. The study in Sources found that a plan the model carried forward made it loop on a stale idea more than 100 times. A checklist the game re-ticks does not go stale.
- **Size.** About 4,000 tokens, with a hard cap. No screenshots. The server has nothing to render them with, words are cheaper, and `Vision` already knows what a picture would show.

### 6. Standing orders: the if-thens, as data

The plan's `if_then` lines are text today. They become a small card that code enforces every tick and the foreman or architect can change, each change with a reason and a lifetime (this milestone, or the whole mission):

| Order | Choices | Default (today's rule) |
|---|---|---|
| Night | sleep, dig in, head underground, keep working | Sleep with a bed, dig in without armor, head down if the work is below |
| Monsters | run, defend only, hunt a named kind | Run |
| Eat below | a food level | 14 |
| Turn back when | pack full, health below a level, never | Pack full |
| Worn tool | make another first, use it up | Make another |
| Digging for ore | never, stairs and tunnels allowed | Never |
| Breaking player-made blocks | careful, allowed in a marked area | Careful |

The digging row shows why this has to be a choice. "Never dig for ore" was added because stairs wore out pickaxes, and it fixed that. It also caused the 20-minute surface walks in the armor tries, because on that seed no deep cave is in sight near spawn. Whether to cut stairs to y=-59 depends on what is in sight and what is in the pack, which is exactly what the foreman's page shows.

### 7. The architect

Called when:

- A request is more than the recipe planner can lay out: several goals, a build, or "set me up a base".
- A building needs designing (section 8).
- The foreman calls `ask_architect`, or code sees a stall: the same milestone still open after a set number of decisions, or three failures in a row.
- You change the goal.

His output is data, never prose for its own sake: milestones, each with checks the game can run, and standing orders. The checks grow from today's `have` and `near` to include `stored` (so many of an item in a named chest), `built` (a blueprint section matched to 98%), `works` (a machine passed its test), `wearing`, and `at`.

He runs on the same middle model as the foreman. His work is detail, not deep reasoning: write the milestones in order, fill in a shape list, pick modules and connect them. The facts he needs (recipes, ore heights, what a farm needs around it) are given to him on the page from the recipe planner, `knowledge.yml`, and the module library, so he does not have to remember them. Code checks everything he writes before it is used: milestones against the recipe planner, designs with the checks in section 8, and machines in the scratch world. A mistake costs one more round, not a failed job. A stronger model is a config line, and it should come only from a lab result, such as a design the middle model keeps failing to fix.

For a plain "get 5 diamonds" there is no architect call at all. The recipe planner already knows the chain, so code writes the milestones from it, free and right every time. Today an Opus call writes that same chain out as prose.

### 8. Building

One format for everything that gets built: a **blueprint**. It is a grid of exact block states with an anchor in the world, cut into sections, with a placing order. Three things can produce one, and everything after is the same for all three:

1. **The architect, with shapes.** He writes a list of shape steps (wall, floor, room, tower, gable or hip roof, stairs, window row, door, battlements) with repeat, mirror, and rotate, plus a material theme. This is the shape-tools result from `05-build-generation-research.md`: 2,773 blocks with nothing missing, against 74 with holes when a model listed blocks. The compiler works out stair, door, and log directions, and adds torches so the floor is lit.
2. **A library module**: a structure file of something known to work (section 9).
3. **A code generator** for standard things: a hut, a storage room, a wall around a site.

Then, in order:

- **Check.** Code rejects a design with floating or falling blocks, blocks the helper could not reach to place, rooms with no way in, blocks outside the material budget, or a size over budget. The fix list goes back to the architect. Two or three rounds at most.
- **Look.** Code draws the design from a few angles as flat images. The architect looks once and fixes what is ugly. This is the only place a model sees a picture.
- **Count.** Blocks become items, items go through the recipe planner, and the result is a list of raw materials and a time estimate.
- **Approve.** You see a ghost of the build at the site and the material list, and say yes. The ghost can be drawn with block display entities, which a vanilla client shows with no mod. For a large build, show the outline and one layer at a time.
- **Stock.** The site becomes a protected zone. The helper makes camp there and fills chests. Each material is a milestone with a `stored` check.
- **Place.** The build skill goes section by section, bottom layer first, so every block has something to rest on. It places as a player does, standing where a player could stand and clicking the face a player would click, since that is what sets a stair's or a door's direction. It puts up scaffolding where needed and takes it down after. No model calls.
- **Compare and repair.** After each section, code compares the world with the blueprint and places or removes what differs. A section is done at 98%. A machine is done at 100%. Damage later, from a creeper or a misstep, is found and fixed the same way.

The foreman is called at section ends and when the build skill reports something it cannot settle: out of a material, a mob problem that keeps coming back, ground that is not what the blueprint expected.

### 9. Machines: farms and redstone

A house that is slightly wrong is still a house. A farm with one hopper facing the wrong way makes nothing. So machines are held to a different standard: **a machine is done when it has been seen to work in the game**.

- **Modules, not inventions.** Each machine is a library entry: a structure file, the rules for its site (how high, how dark, what must be spawn-proofed, where a player has to stand), a test, and a playbook for anything alive (villagers, a name-tagged zombie). The architect chooses modules, sizes what can be sized, and connects them to the base. He does not invent the mechanism. `05-build-generation-research.md` found no public generator that claims a working mob farm, and working designs for 26.3 exist as files.
- **The game is the simulator.** The helper lives inside the server, which no Mineflayer agent does. The plugin can paste a module into a scratch world, flip its input, let the game run some ticks, and read its output. That is a real test in the real engine. Vanilla's own block-based game tests work the same way (a start block sends a pulse, an accept block passes the test) and can be used where they fit. The scratch world is never the survival world, and the helper itself still has no commands.
- **Small redstone can be composed.** A door, a lamp circuit, an item sorter slice: the architect may assemble these from parts, and the result is kept only if it passes in the scratch world. A circuit that was not tested is reported as untested.
- **Proof in the real world.** After the helper builds the machine in survival, the last milestone is a `works` check: for a redstone machine, the output responds to the input; for a farm, the collection chest gained at least so many items in so many minutes with the helper standing at the marked spot.

Order of difficulty, and so the order to build them: an auto-smelter (hoppers, a furnace, chests), a crop farm with water and pistons, a piston door, a dark-room mob farm with a drop, and last an iron farm, because moving villagers is a skill of its own.

### 10. Getting materials

The gathering hands stay. Four things change.

- **Where to look is the foreman's call.** The six search moves become options of `explore` and `descend`. The scene shows what is in sight, the notebook what was seen before, and the rules' usual order is the default.
- **Digging is allowed when it is the better choice.** Stairs to diamond level and a tunnel at y=-59 are an ordinary player strategy, and not x-ray, since nothing hidden is used to choose where to dig. The page shows the cost (blocks to dig against pickaxes held).
- **Chests and camps.** Before a deep trip the helper makes camp at the way down: a bed, a chest, torches, and spare gear in the chest. A death then means waking at the camp with spare tools a short walk from the drops. In armor tries 2 and 3 the helper died twice in a row far from spawn and lost a helmet and chestplate it had already made.
- **Picking up what later milestones need.** If diamonds show while the helper is after iron, that is a notice, not something to walk past.

### 11. Staying alive

Reflexes and the fighter stay as they are: code, every tick, run first. `05-combat-and-survival.md` holds. The models add four things that are judgment, not reaction:

- **Posture** through the orders card: run, defend only, or hunt a named kind for a milestone that needs its drops.
- **Timing.** The page says how long until dusk and how far the camp is.
- **Getting ready.** Armor and a shield before a deep trip are a milestone the game checks, not a hope.
- **A safe place to work.** A build site and a camp are lit and have a bed. Most deaths in the runs happened at night in the open with nowhere to go.

The score is the one that doc sets: deaths per hour and whether the job carried on, not kills.

### 12. Lessons

Today a lesson is a new order for the search moves. It becomes one line of advice with tags (the item, the biome, the situation), and it has to earn its place the way it does now: on trial until it has helped twice, dropped after two misses. After a mission, code pulls out the facts (what found each thing, how long each milestone took, what killed the helper), and one small-model call writes at most three lines from them. That call is not urgent, so it can go through the half-price batch endpoints. The three lessons that best match the current milestone go on the foreman's page.

Models never write skill code while the game runs. That decision in `02-how-we-make-it-better.md` stands. New skills come from reading the logs and writing code with tests.

### 13. What it costs

Prices are per million tokens, read from OpenRouter's model list on November 29, 2026. A foreman call is taken as 4,000 tokens in and 300 out.

| Tier | Examples | In / out | One foreman call | 50 calls (a two-hour job) |
|---|---|---|---|---|
| Small | Claude Haiku 5.5, GPT-6 Luna | $0.10 / $0.50 | $0.0006 | $0.03 |
| Middle | GPT-6.1 Terra | $1 / $5 | $0.0055 | $0.28 |
| Upper middle | Claude Sonnet 5.5, GPT-6.2 Sol, Gemini 4 Carbon | $2 / $10 | $0.011 | $0.55, or about $0.31 with the fixed part of the page cached |
| Top | Claude Opus 5.5 | $4 / $20 | $0.022 | $1.10 |

An architect call on an upper-middle model (6,000 in, 1,500 out) is about $0.03. A building design with its check rounds and one look at the pictures is about $0.25.

So, as estimates until the lab measures them:

| Job | Calls | Cost |
|---|---|---|
| A question in chat | 1 desk | under $0.001 |
| "Get 5 diamonds" | about 25 foreman, no architect | $0.02 to $0.30 |
| Diamond armor from empty hands, two hours | about 50 foreman, 3 architect | $0.04 to $0.65 |
| A 5,000-block house, designed, gathered, and built | 1 design, about 60 foreman | under $1 |
| Mine AI MCP's dragon run, for scale | 388 calls on one growing transcript | about $93 |

Today's armor run costs under ten cents, so this design spends more than today, on purpose. The number that matters is cost per job that succeeds. In the study in Sources, a middle model cost twelve times more per call than a small one and under four times more per success, because the small one failed half its runs.

What keeps the bill where it is:

- **A page, never a transcript.** Every call is about the same size, at minute 5 and at minute 500.
- **No calls inside skills.** Walking, mining, placing, and fighting are free.
- **Code plans what has one right answer.** Recipes, block order, materials.
- **Caching.** The system text and the tool list, about 2,500 tokens, are the same on every call. On Claude models that needs a `cache_control` field in the request, and cached reads cost a twentieth of the input price. A `session_id` per mission keeps OpenRouter on the same provider so the cache is hit. The study in Sources measured 47% to 71% off its bills from caching.
- **A budget in dollars.** A cap per mission ($1 to start) and per day replaces the 40-turn limit. The helper says in chat when it has used half and stops at the cap with what it has.
- **A fallback of the same tier.** A desk call that fails should not be retried on Opus.

Which model for which role is a config line, and the lab should choose it, not this doc. Starting points: the desk on a small model once it passes the listener sentence list; the foreman and the architect on one upper-middle model, since judgment is what the runs lack. Then step them down a tier on the same seeds and the same courses, and keep the cheapest one that holds the success rate. No role starts on Opus.

### 14. Testing the brain without walking

A lab trip takes 5 to 110 minutes, and most of it is the helper walking. Decisions can be tested much faster than that.

- **Shadow first.** Before the foreman controls anything, every decision point logs the page, the rules' choice, and what the foreman would have chosen. That costs cents and shows where the two differ.
- **A decision set.** About 50 recorded pages, each with a note on which answers are acceptable. A change to the prompt or the model runs against all 50 in a minute for a few cents, before any lab time is spent.
- **Rules against foreman, same seeds.** The rules are the baseline. The foreman has to beat them on success rate and deaths per hour to keep control of a decision point. Method as in `04-testing-dialogue.md`.
- **Numbers per run.** Success, deaths per hour, foreman calls per hour, cost per success, and flags for loops and for a notice that got no answer.

---

## Why this shape

| Choice | Instead of | Why |
|---|---|---|
| The foreman is called when something happens | A call before every action, or a call every N seconds | Calls land where a choice exists. Mine AI MCP paid for 388 calls; the current helper makes 8 and misses the choices |
| Skills that run a few minutes | One `get_items` for everything, or one tool per block | Small enough that a wrong choice costs minutes, not the run. Large enough that a job is tens of calls, not thousands |
| One fresh page per call | A chat history | 88% of Mine AI MCP's cost was rereading. A page also survives a restart |
| Milestones with game checks, and orders as data | A plan in prose | Code can run and check data. It can only print prose |
| Today's rules as the default and the fallback | Deleting them | Nothing gets worse on day one, no key still works, and the lab has a baseline to beat |
| One middle model for the foreman and the architect | The cheapest, or a strong model on top | The cheap tier lost half its runs to judgment in the study. The architect's work is detail that code hands him and then checks, so it needs no stronger model |
| New ground fixed in the route search, with saved courses | Special cases in jobs, found on long trips | A move or a cost fixes every route that needs it. A course takes a minute and keeps the fix fixed |
| Code lists the ways through, the model picks | The model reading coordinates, or code always choosing | Models weigh choices well and do geometry badly. Code does geometry well and cannot weigh the goal, the pack, and the time of day |
| Shapes compiled by code | A model listing blocks, or a model running its own code on the server | Block lists come back with holes. Running generated code inside the game server is a risk with no need: shapes with repeat and mirror cover walls, towers, and roofs |
| Library modules for machines, tested in the game | A model inventing a farm | No generator claims a working farm. The game itself can say whether one works |
| Words for the scene | Screenshots | The server cannot render them, they cost more, and `Vision` already has the facts |

Why this is the clean version and not a pile of new parts: it adds six ideas (skill, notice, orders, milestone, blueprint, course) and one loop (something happens, the foreman gets a page, he picks skills). There is one model tier for all the thinking, and one place where ground is handled, the route search. Several special cases that exist today become ordinary uses of that loop and can be removed: the advisor's two prompts and the judge, the `search` argument on `get_items`, the prose plan, the planner-after-any-failure rule, and the golem question on the unmerged branch. Every finish line is one kind of thing, a game check. Everything built is one kind of thing, a blueprint.

**Left out on purpose:**

- **A model checking every action.** The game checks. A second model reading every receipt doubles the calls to guess at what the inspector knows.
- **Pictures in the loop.** Only the architect looks at pictures, and only of designs.
- **More than one helper.** The notebook makes it possible later. One helper has to be good first.
- **Models writing code at run time, a vector database, fine-tuning.** Tagged lessons in SQLite cover memory at this size.

---

## Phases

Each phase has an exit test. Update the status and the notes below as phases finish.

| Phase | What | Exit test | Status |
|---|---|---|---|
| A | **Eyes, hands, shadow.** The scene in words with handles. Places and sightings saved in the notebook. `go_to`, `explore`, `descend`, `come_up`, `mine`, `tunnel`, `make`, `hunt` offered as skills. Decision points raised from where `Foreman.prepare`, `Foreman.failed`, and `Prospector` decide today. The foreman runs in shadow only. Caching, per-role fallbacks, and a why on every call. Saving the ground on every failure and replaying it as a course. | Each skill passes its own lab test. A recorded set of at least 50 decision pages exists, with the rules' and the foreman's choices side by side. The five built courses and at least 20 saved ones replay in the lab. `!get` behaves exactly as before. | Not started |
| L | **The land, alongside every phase.** Ways through as receipts. The survey. Variants for kinds of ground that keep coming back. Fixes go into moves, costs, safety checks, and the executor. | Stalls per kilometre in the survey at half the first survey's number, and every saved course passing. Then keep halving. | Not started |
| B | **The foreman decides.** Orders as data. Milestones from the recipe planner for plain gets and from the architect for the rest. Dollar budgets. The guards in section 4. | On the same seeds, diamonds and armor from empty hands: the foreman beats the rules on success rate and deaths per hour, at under $0.50 a mission. | Not started |
| C | **Chests and camps.** `stash`, `take`, `make_camp`, chest contents in the notebook, respawn at camp. | Three armor tries with no finished piece lost to a death. | Not started |
| D | **Follow a blueprint.** The blueprint format, the placing solver for block states, `prepare_site`, `build`, `repair`, the `built` check. | A small hut from a library file, materials given by the lab: at least 98% match in 9 of 10 runs, and repaired after a creeper is set off beside it. Then the same with the materials gathered. | Not started |
| E | **The design office.** Shapes, the compiler, the checks, the pictures, the material count, the ghost, your approval. | "Build me a small oak and cobblestone house here", from the sentence to a finished house, in survival. | Not started |
| F | **Machines.** The module format, the scratch-world test, the `works` check, the first modules in the order in section 9. | An auto-smelter and a piston door pass in the scratch world and again in the survival world. A mob farm fills its chest at a measured rate. | Not started |
| G | **Big builds.** Sections across sessions, larger sites, the castle from `02-how-we-make-it-better.md`. | That doc's Phase 5 test. | Not started |

### Notes for whoever starts Phase A

- Start with shadow mode and with saving the ground on every failure. Neither changes behavior, and together they produce the decision set and the course set every later phase is tested on.
- The scene is a formatting job over `Vision.caves`, `shafts`, `cliffs`, `peaks`, `horizon`, `biomes`, and `Structures.inSight`. Handles need the sightings table from `05-perception-and-exploration.md`, which is not built yet. `Structures` and `Prospector.knownOpenings` already save part of it.
- Do not split `Foreman` up in one go. Offer the pieces as skills next to `get_items`, raise decision points with the current behavior as the default, and take code out only when the foreman has beaten it in the lab.
- The vine stall and the dig through water behind gravel are still the most common body failures (`05-long-tasks.md`). They will show up under any brain. They should be the first saved courses, and their fixes go where section 3 says.
- Cheap fixes that do not wait for any of this: a fallback model of the same tier for each role, caching on the mission prompt, and trying a small model on the desk against the listener sentence list.
- Paper 26.3 is on the stable channel now (build 265, November 28, 2026). The lab compose file still asks for the experimental channel, and `04-mvp-plan.md` still calls it beta.

---

## Facts checked for this doc

Checked November 29, 2026.

- **Model prices and features**: OpenRouter's public model list. Every model named here takes tools, structured outputs, and images.
- **Prompt caching**: OpenRouter's guide. Claude models need `cache_control` in the request and cache prompts from 512 tokens; a cache write costs 1.25 times the input price and lasts 5 minutes, or twice the price for an hour. OpenAI and Gemini models cache on their own.
- **Reading structure files**: Paper's `StructureManager.loadStructure(File)` and `Palette.getBlocks()` read vanilla `.nbt` files with no extra library. `schematic4j` reads `.litematic` and `.schem`.
- **Game tests**: block-based tests and the `/test` command are in the vanilla server since 1.21.5. They are meant for a flat world of their own and replace the ground around a test, which is why the scratch world is separate.
- **What a study of hands-off Minecraft agents found** (October 16 to November 14, 2026): tool fixes first, then model judgment; a carried plan made things worse; cost per call against cost per success; savings from caching.
- **Usta**, a Claude building mod for 26.3: builds from a kit of components with an automatic audit and previews, places blocks directly (not survival), and reports redstone it could not test as untested.

## Sources

- OpenRouter model list: [openrouter.ai/api/v1/models](https://openrouter.ai/api/v1/models)
- OpenRouter prompt caching: [openrouter.ai/docs/guides/best-practices/prompt-caching](https://openrouter.ai/docs/guides/best-practices/prompt-caching)
- Rayman Jamal, "What AI agents do when left alone: Claude, GPT and a free local model in Minecraft", November 25, 2026: [rrjamal.ca/articles/ai-agents-left-alone-results](https://rrjamal.ca/articles/ai-agents-left-alone-results)
- Usta: [github.com/latentcore/usta-minecraft-claude](https://github.com/latentcore/usta-minecraft-claude)
- Paper API, structures: [StructureManager](https://jd.papermc.io/paper/26.3/org/bukkit/structure/StructureManager.html), [Palette](https://jd.papermc.io/paper/26.3/org/bukkit/structure/Palette.html)
- Paper 26.3 builds: [fill.papermc.io/v3/projects/paper/versions/26.3/builds](https://fill.papermc.io/v3/projects/paper/versions/26.3/builds)
- schematic4j: [github.com/SandroHc/schematic4j](https://github.com/sandrohc/schematic4j)
- Game tests: [Minecraft Java Edition 1.21.5 notes](https://www.minecraft.net/en-us/article/minecraft-java-edition-1-21-5), [Minecraft Wiki, GameTest](https://minecraft.wiki/w/GameTest)
- Earlier docs in this repo: `01-sota-research.md` (Mine AI MCP's cost, Astra + Jev's split), `05-build-generation-research.md` (shape tools, farm files), `05-long-tasks.md` (every run quoted above)
