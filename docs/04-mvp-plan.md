# MVP Plan

Written October 9, 2026. Updated October 10, 2026: production is Paper on the existing Apex world, and the helper is a plugin. Builds on `01-sota-research.md`, `02-how-we-make-it-better.md`, and `03-deployment-strategy.md`. Where this doc disagrees with those, this doc wins for the MVP.

---

## The short story

A helper lives in your Apex world, the same 26.3 survival world you and your friends play in. You talk to it in chat.

You type `get 5 diamonds` (a `!` in front still works). It works out what that needs (an iron pickaxe, which needs iron, which needs a furnace and coal, which needs a stone pickaxe, and so on down to punching a tree), skips whatever it already has, and goes and does the rest. It mines blocks it can see, fights off or runs from mobs, eats when hungry, and retreats if a fight is going badly. When it's done, it comes back to you and drops the diamonds at your feet.

It plays fair. It follows survival rules, never gets operator rights, and can't use commands. It's careful with your builds: by default it won't break blocks that look player-made, and it never touches areas you've marked.

The hands are code: a Paper plugin that mines, crafts, walks, and fights back on the spot, plus our own code that walks the recipe tree and checks results against the game. Mine AI MCP's action list is the spec for those hands, not a program we run. The decisions are a model's, through OpenRouter. It reads the request, writes a plan, and then picks the helper's next tool, one at a time, until the game confirms the request is done.

On the technical side: Apex stays your world, switched from vanilla to **Paper 26.3**. Paper is the same game with a place to load your own server code. Your girlfriend keeps the normal launcher and joins the same address. The helper will live inside that server, so it never logs into Microsoft and never needs its own account. Online mode stays on, so real players still do.

---

## What you'll be able to do

| Command | What happens |
|---|---|
| `get <count> <item>` | Gets any survival item, gathering, crafting, and smelting everything needed. Example: `get 5 diamond`, `get 64 oak_log`, `get 1 bucket`. A `!` in front is optional. `get me 5 diamonds`, `grab some oak logs`, and `fetch a stack of torches` are the same command. "a few" is 3, "a couple" is 2, "some" is 8, "a stack" is 64. Starts a mission, so it needs an OpenRouter key. |
| Plain chat with its name | `Builder, I need a bucket` is turned into a command by a small model, when the line is not already a command like the row above |
| `come` | Walks to you. `come here` is the same |
| `give` | Comes to you and drops what it gathered |
| `status` | Current job, inventory highlights, health, recent problems |
| `inventory` | Opens a live view of what the helper is carrying: armor, off hand, pack, and hotbar. Look only; clicks change nothing. `/minegoon inventory` from the console prints the same contents as text. `inv` is the short form |
| `stop` / `pause` / `resume` | Stops or pauses the current task |
| `protect <radius>` | Marks the area around you as off-limits for breaking. `protect this area` uses 16 blocks |
| `allow <radius>` | Lifts the careful-building rule in an area for the current task (for example, "tear down that dirt hut") |
| `watch` / `back` | Follows the helper in spectator, through its eyes. `back` returns you to where you were, in the game mode you had. Anyone can use it. Nobody is moved unless they ask |
| `chase` | Follows the helper in spectator from behind and above, looking at it, like the game's third-person view. A wall pulls the camera in. `watch in third person` means the same. `back` ends it |
| `free` | Stops following the helper but stays in spectator where the camera was, free to fly around. Sneaking while following does the same. `back` still returns you to where you were before following |

When a `!get` finishes, the bot comes back to you and hands the items over on its own.

---

## Decisions so far

| Question | Answer |
|---|---|
| Server | Apex, Paper 26.3, online mode, same world |
| Where the helper runs | Inside the Apex server, as server code |
| Model access | OpenRouter only (Claude, Gemini, and later Jev are all reachable through it) |
| "Come back" | Come back to you and hand over the items |
| Builds | Careful by default; can be overridden for a task |
| Players | You and a few friends, normal vanilla launchers |
| Bot account | None |

### Server software: decided, Paper on the same world

Decided October 10, 2026. This replaces the October 9 choice of a second Java account.

Vanilla has no place to add server code, so a helper there has to log in as a real player. Paper is Mojang's game plus a plugin folder. Players still use the normal launcher. The helper is created by the server itself, the way a minigame server creates NPCs, so Microsoft is never asked and a second account is never bought. Online mode stays on. Friends keep joining with their real accounts. Adding another helper later is another instance of that same server code, not another login.

Fabric was the other one-click option on Apex. It can also run server-only mods, but Apex treats it as a modded server, and one content mod would force every player to install Fabric and match versions. Paper plugins leave the client alone.

**What she does.** Nothing changes. Same server address, vanilla launcher, newest release she already has (26.3 today). When 26.4 ships, either update Apex to Paper 26.4 once that build exists, or drop [ViaVersion](https://hangar.papermc.io/ViaVersion/ViaVersion) into `plugins/` for the few days before that. ViaVersion lets a newer vanilla client join an older server. She still installs nothing. New blocks from 26.4 appear only after the server itself updates. Last time that plugin landed three days after the release (26.3 on Sep 15, ViaVersion on Sep 18).

**What you do once, in the Apex panel.** Paper's own steps are in [Migrating to Paper](https://docs.papermc.io/paper/migration/). Apex's panel steps are in [Change your server version](https://apexminecrafthosting.com/guides/minecraft/control-panel/how-to-change-your-server-version/).

1. Stop the server. In the panel, create a backup, and also download that world zip to your Mac. Apex keeps only one panel backup at a time.
2. In **Game File**, search `Paper` and pick **26.3**, the same version the world is already on. Do not pick Paper 26.2. A 26.3 world will not load on 26.2.
3. Press **Change Version**. If a prompt offers a new world, or **Reset Server Files**, decline it. Switching does not delete files on its own. Keep this world.
4. Restart. Join from your normal 26.3 launcher. Check the base, a Nether portal, and the End if you have been there. Then she joins the same way.
5. Leave `online-mode=true`. Leave the whitelist as it is.

Paper 26.3 is still the beta channel. As of October 9, 2026 the newest build is **169** ([downloads](https://papermc.io/downloads/paper), experimental builds on; the front page still features stable 26.2). If the dropdown has no Paper 26.3, stop and use Apex's custom jar flow with that 26.3 build, named the way the panel asks (usually `custom.jar`). Do not fall back to 26.2.

Paper may nudge a few mechanics (mob caps, redstone timing). Play first. Tune those configs only if a farm feels wrong.

Going back to the vanilla jar is possible, but Paper moves a handful of level files on first start. Follow [Paper's migration guide](https://docs.papermc.io/paper/migration/) rather than only swapping the jar. The downloaded backup is the clean undo.

---

## How it fits together

```mermaid
flowchart LR
  you[You and friends: vanilla launcher, 26.3 or newer]
  subgraph apex [Apex hosting]
    server[Paper 26.3, online mode, same world]
    subgraph plugin [Minegoon plugin]
      helper[Helper: no Microsoft login]
      brain[Planner, missions, chat]
      db[(SQLite: missions, zones, placed blocks)]
    end
  end
  or[OpenRouter]

  you --> server
  helper --> server
  brain --> helper
  brain --> db
  brain --> or
```

Everything runs inside the plugin on the server. Your Mac is only needed for the practice server.

One `!get` goes like this:

1. **Chat.** The bot sees `get 5 diamond`, or a sentence such as `get me a few diamonds`. Either way it becomes a mission: a row in SQLite holding the request.
2. **Plan.** The strong model calls `plan_preview`, which is our code working backwards from diamonds. They need an iron pickaxe, which needs 3 iron ingots and sticks; the ingots need raw iron smelted with fuel; the raw iron needs a stone pickaxe; and so on. It skips anything already in the inventory and says where each raw thing is found. The model then writes a plan in stages, and the checks that say when the request is done.
3. **Do.** Each turn, a model picks one tool: `explore`, `mine`, `make`, `eat`, and so on. The plugin runs it and returns a receipt of what the world actually did, and why the tool stopped.
4. **Survive.** Reflexes in the plugin fight, run away, and heal without being asked, also while the model is thinking. Everything slower, such as eating, sleeping, worn tools, and packing for a deep trip, is the model's call, guided by rules of thumb in its instructions.
5. **Check.** `finish` is refused until the game confirms the plan's checks, such as the inventory count.
6. **Recover.** When a tool stops (nothing in sight, a pickaxe about to break, a death), the strong model reads why and picks what to do next. A mission stops on its own only at its limits (turns, strong-model calls, minutes), or when one tool fails the same way three times in a row.
7. **Return.** `bring_back` walks back to you and drops the items.

---

## What we reuse and what we build

**Spec, from Mine AI MCP (MIT license). Read it, do not run it.** Their body is a Mineflayer client, which cannot spawn inside Paper and cannot join this online-mode world without an account. Take the behavior, rewrite it as plugin actions:

- The action list: collect (find, mine, pick up, close off lava first), craft, smelt, place, equip, eat, drop at a named player, pick up items after a death, navigate.
- The reflex settings, such as the health level below which it stops picking fights.
- The receipt idea: every action reports what the world actually did.
- Their progression script `scenarios/default/progression/progression-to-diamond.ts` as the order of work for a diamond trip.

**Reused from elsewhere:**
- The `itzg/minecraft-server` Docker image for the local practice server, set to Paper 26.3.
- Paper's API for block, inventory, and player data. Spawning the helper itself is the one piece that has to touch server internals, and that code stays in one file so a Minecraft update only breaks that file.

**Built by us:**
- **The Paper plugin.** It spawns the helper, listens to chat, runs actions, and keeps its missions in the plugin data folder. A trip keeps going when your Mac is asleep, because the plugin is on Apex.
- **The "get anything" planner:** working backwards from the item you asked for to raw materials. Recipes come from the running server itself, and tool tiers from the server's own block data, so they always match the game version. A short hand-written table says which blocks and passive mobs drop what.
- **Missions, and the game checks that end them.**
- **Trips:** finding a block it can see, the retreat rules, and walking back to you.
- **Build safety:** the navigator refuses to break protected blocks.
- **Chat commands and model calls** through OpenRouter. The key lives in the plugin config on the server, not in git.
- **Practice runs:** a script that runs trips over and over on a copy of your world and records the results.

---

## Zoom in

### 1. Connecting to Apex

- The server is Paper 26.3 in online mode. Real players log in with Microsoft, as they do now.
- The helper is spawned by our plugin. It has an inventory and a position, and it never opens a client connection, so it has no account.
- Never give the helper operator rights. That's what keeps it from cheating, even by accident.
- Do not install a third-party fake-player plugin. The ones that exist stop short of 26.3 or only puppet a player for farms. Our plugin owns spawning and actions.
- ViaProxy, Mineflayer, and a second account are retired. Mineflayer still only speaks 26.1.

### 2. The "get anything" planner

**What it is:** a function that turns "5 diamond" into an ordered list of jobs.

**How it works:**
- Every item has a source. It's crafted (handed to `craft_item`), smelted (input plus fuel), dropped by a block that needs a certain tool tier, or dropped by a mob.
- The planner works backwards from the item, subtracts what's already in the inventory, and adds tool requirements on the way (diamond ore needs an iron pickaxe or better).
- Shared needs are merged. Iron needed for both a pickaxe and a bucket becomes one "get raw iron" job.
- Mob-drop items (string, leather) are allowed only for passive mobs in the MVP. Hostile drops wait for the combat phase.

**Why code and not a model:** recipes have one right answer, and code gets it right every time for free.

### 3. Missions and checks

- Each request is a SQLite row: the request, the plan, its "done when" checks, and a log line for every tool call with its receipt.
- Checks only use game facts: an inventory count, or how close the helper stands to a player.
- If the program restarts, the mission carries on from its log.
- Deaths: the log gets a note with where the helper died and how long its items last, and the model calls `recover_items`. That only works within 5 minutes, because dropped items disappear.

### 4. Trips and coming back

- **Going down.** The bot looks through everything within the server's render distance for blocks it can see from where it stands, and walks to the nearest one. A block counts when a face is open to air or water and a straight look from its eyes reaches that opening without crossing a solid block. Buried ore is invisible to it, and so is the inside of a dark cave when it stands in daylight. Its route digs a staircase rather than a straight drop, so it can walk back up. If nothing is in sight, the tool stops and says so. The model then picks an `explore` move from the ones the knowledge file lists for that thing (`plan_preview` shows them), or heads toward ground it has not seen.
- **Stopping to think (code stops, the model decides).** A tool stops and says why when any of these happens, and the model picks what to do next:
  - it is hurt and has nothing to eat
  - it is hungry and has nothing to eat
  - its last tool for the work is about to break
  - its inventory is full
  - it is getting dark, it is under the open sky, and it has no armor
  - you type `!stop`, which ends the mission
- **Finding you.** The plugin asks the server where every online player is, so it is not limited to what a client could see. It walks to you. If you are offline or in another dimension, it goes to the spot where you gave the task and drops the items there, marked as yours.
- **Handing over.** The drop action walks to you and tosses the items.

### 5. Being careful with your builds

Vanilla doesn't record who placed a block, so "player-made" has to be a well-chosen guess. The rule lives in our navigator, which decides for every block whether breaking it is allowed, more expensive, or forbidden:

- **Always forbidden:** anything inside a `!protect` zone.
- **Forbidden by default:** block types that rarely appear naturally underground or in the wild: planks, glass, bricks, stone bricks, wool, concrete, beds, chests, doors, torches, rails, crafting tables, furnaces, and so on. These can still appear in villages and mineshafts, so in those places the bot treats them as off-limits too, which is the safe side.
- **Allowed:** natural blocks, plus blocks the bot placed itself (its own scaffolding and staircase blocks, which it records in SQLite).
- **Override for a task:** `!allow <radius>`, or a request the model clearly reads as "break this" ("tear down that dirt hut"), lifts the default rule in that area for that task only. `!protect` zones can never be overridden.

### 6. Where models are used

All model calls go through OpenRouter, so swapping models is a config change.

| Use | Model | When |
|---|---|---|
| Reading a sentence aimed at the helper: answer it, act on it, or start a mission | `desk-model` in the config, small and fast | When you talk to the bot instead of typing a command |
| Writing a mission's plan and handling surprises | `planner-model` in the config, a strong model | At the start of a mission, after a tool stopped short, or after news such as a death |
| A mission's turns that go to plan | `desk-model` | Every other mission turn |
| Nothing | No model | Recipes, the steps of a craft or smelt, walking, fighting back, reflexes, healing, the checks that end a mission |

Every step of a mission is a model turn, so a long trip makes hundreds of calls, most of them to the cheap desk model. When the model finds something where the knowledge file did not say, or a way of looking keeps failing, it saves a lesson with `learn`. A lesson is kept in `lessons.json`, one per thing, the newest replacing the old, and `plan_preview` shows it next time.

### 7. Practice before the real world

- Download a copy of your Apex world and run it locally in Docker as Paper 26.3, bound to `127.0.0.1`. This is the practice world. Same software as Apex, so a plugin that works here works there. M1 through M4 happen here, before the plugin is uploaded to Apex.
- A script restores the world copy, runs a trip such as `!get 5 diamond` from a set start point, and records whether it succeeded, how long it took, deaths, model calls, and whether any protected blocks were broken. Then it repeats.

### 8. Easy to run

- The helper starts with the Paper server. It greets in chat when it spawns.
- The OpenRouter key lives in the plugin config on the server. That file is not committed.
- Code layout: one Paper plugin. Java 25, the same runtime Apex already uses for 26.3.

```
minegoon/
  docs/
  infra/          practice server (Docker, Paper 26.3)
  server/         the Paper plugin
    spawn/        create the helper; the only file that touches server internals
    world/        block snapshots, positions, and the route finder
    actions/      mine, craft, smelt, place, move, each returns a receipt
    planner/      "get anything" recipe planner
    jobs/         the worker thread, mission storage, and result lines
    knowledge/    where things are, how to look for them, and lessons kept
    trips/        one skill each: explore, gather, farm, fill, fight, retreat, return to you
    safety/       protected blocks and zones
    chat/         commands, chat, and the console command
    agent/        the front desk, missions, and the tools a model can call
    models/       OpenRouter calls and briefings
  scripts/        practice-run script
```

---

## Milestones

Each milestone has an exit test. Update the status and notes as each one finishes.

| # | What | Exit test | Status |
|---|---|---|---|
| M0 | **Paper switch** | Apex is Paper 26.3, same world, online mode still on. You and your girlfriend join with the normal 26.3 launcher, same address. Base, Nether, and End still look right. No second account. | Not started |
| M1 | **Helper exists** | On the local Paper 26.3 practice world, the plugin spawns the helper with no account. A normal 26.3 client sees it. `!come`, `!status`, and `!stop` work. It mines, crafts, smelts, and places once each, and every receipt matches the world. | Mostly done. Spawns with no account on build 169; mines, crafts, smelts, places; status, stop, pause, resume work from the console. Not yet checked: seeing it from a real client, and `!come` / chat from a real player. |
| M2 | **Get anything** | `!get` works for: oak_log, stone_pickaxe, iron_ingot, bucket, shield, and 32 torches. Each succeeds in 8 of 10 runs from an empty inventory. Restarting the Paper server mid-run doesn't lose progress. | In progress. oak_log and wooden_pickaxe pass; iron_ingot passed 4 of 4 runs (146 to 184 s). A restart mid-run resumed and finished. Not yet run: stone_pickaxe, bucket, shield, 32 torches, and the 10-run counts. |
| M3 | **Mining trips and coming back** | `!get 5 diamond` from an empty inventory succeeds in 8 of 10 practice runs. The bot returns to you and hands over the items. At most 1 death across the 10 runs, and items recovered when it does die. | In progress. 1 diamond (102 s) and 3 diamonds (285 s) from empty succeeded with no deaths. A death during an iron run was recovered and the run finished. Not yet run: 10 runs of 5 diamonds. |
| M4 | **Build safety** | In the practice world, with a test base in the way of a trip, the bot finishes the trip without breaking a single protected or player-made block. `!allow` lets it clear a marked hut. | Started. A 30-block `!protect` zone at spawn sent it 31 blocks out for logs; zero guard catches in every run so far. Not yet run: the test base and `!allow` hut. |
| M5 | **Real world** | Back up the Apex world first. Then three supervised `!get` trips on Apex (one of them diamonds), all succeeding, with no damage to builds. Also two "hidden" items never tried in practice (for example, 64 stone_bricks and an iron_axe) succeeding on the first try. | Not started |

**The MVP is done when M5 passes.**

---

## Risks and fallbacks

| Risk | Why it matters | Fallback |
|---|---|---|
| Paper 26.3 is still beta | The world is already 26.3, so stable Paper 26.2 cannot open it. A bad build can misbehave. | Downloaded backup before the switch. If the panel has no Paper 26.3, use the custom jar for build 169 or newer. Undo with the backup, or follow Paper's migration guide back to vanilla. |
| Spawning a player is version-sensitive | Paper's public API does not include "create a survival player." That call sits on server internals and can break on the next Minecraft version. | Keep it in `server/spawn/` only. M1 proves it on 26.3 before any planner work. |
| Guessing "player-made" wrong | The bot might break something you care about | Strict defaults, `!protect` for anything important, and a world backup before every M5 session. |
| A newer launcher than the server | She updates on release day, Paper and ViaVersion follow a few days later. | Stay on the current server until ViaVersion supports her version, then drop that plugin in. Update Paper when its build for that version exists. She never installs a mod. |

---

## Not in the MVP

- Fighting hostile mobs on purpose (hunting for drops), the Nether, the End, and the dragon.
- Building anything beyond its own scaffolding and staircases.
- A web dashboard. Chat plus a log file is enough.
- Jev. Revisit for fast fight decisions in the mansion phase.
- More than one bot.
- Always-on cloud hosting.

---

## Where we are

Done: the production path is decided (Paper 26.3 on Apex, helper as a plugin, no second account), and the whole MVP plugin is written and running on the local practice server. See the milestone table for what has been proven.

Done October 14, 2026: the redesign after the long-trip suite. The helper now has a knowledge file of where things are and how to look for them (`server/src/main/resources/knowledge.yml`), sees everything unhidden within render distance, never gives up on a task, asks a model only when that knowledge falls short, and keeps what worked as lessons. It also has a fighter for hostile mobs and a cheap way to spot structures from marker blocks. The faster skills suite (`scripts/long-tasks.sh N skills`) checks each piece in minutes. Results are in `05-long-tasks.md`.

Done October 14, 2026, second half: mobility and the open problems from pass 10.

- **Moving like Baritone.** The helper no longer glides. A route is a list of typed moves (walk, sprint, swim, step up, drop, jump a gap, pillar, ladder, dig down, bridge), each costed in game ticks the way Baritone counts them. A* plans 80-block legs and plans the next one while the current one runs. Every tick an executor presses real keys (forward, jump, sprint, sneak), so gravity, water, ladders and fall damage all happen. Code: `server/src/main/java/dev/minegoon/world/path/` and `actions/PathExecutor.java`. The moves suite (`scripts/long-tasks.sh N moves`) times seven courses: a 300-block trek, a cliff, a 6-deep pit, a ravine, a gap, a lake to swim, and a pool under a lid to come up from for air.
- **Reflexes:** a water-bucket clutch on a long fall, and climbing out of lava or off a magma block.
- **Nights:** with no sword at night on the surface (just after a respawn, say), it digs two down, covers the hole, and waits for morning.
- **Tools:** a worn tool's last uses go on targets in sight. The false "no sword at night" was swords being worn out on dirt and logs; tools are now chosen by cost including wear.
- **Fights:** no strafing or backing off over a drop or into lava; an axe against a raised shield; backing off while its own shield is disabled; wears the best armor it carries; shoots a bow at range with the arrow's drop worked out, checking the arrow's whole curve first. The deep kit adds an iron helmet and chestplate, and a bow and arrows when they are cheap to make.
- **Impossible tasks:** the model is asked first when there is no plan, or nothing known about where to find a raw thing. A "no" stops the task with the reason. While a task runs, the helper reports every 10 minutes, asks for an idea after 10 minutes with no progress, and stops after 30.
- **Small things:** structures seen are saved per world; the test harness keeps lessons and structures between suite runs, and restarts the practice server if it was running.

Done after that: three full skills passes (11 to 13). Pass 13 got 45 of 57 runs, up from 38: every moves course and fight at 2 or 3 of 3, and bedrock refused up front every time. The bugs those passes found are fixed (see `05-long-tasks.md`).

Done October 15, 2026: real game speed. Passes 11 to 13 ran the helper's loops faster than the game's tick, so it mined about three times faster than a player could. Every loop now takes one real tick, which dropped pass 14 to 37 of 57 and showed a set of bugs, mostly in jungles: vines, canopies, sand refilling dug stairs, magma, a walk home that never fought, and a step clock that let one walk hang for minutes. All are fixed (see "Passes 14 to 21" in `05-long-tasks.md`). The one-repeat pass after most of the fixes got 14 of 19, including a diamond in 14 minutes. Scores from before and after the change are not comparable.

### Phase: the agent loop

Written October 20, 2026. Built and unit tested. It has not had a lab pass yet.

The short story: before this, a sentence that named the helper was turned into one of the fixed commands. So "strip mine for a diamond" or "get logs and stone, then come back to me" could not be asked at all. Now the helper works a request like that out for itself. A strong model reads it and writes a short plan. Then the helper goes through it one step at a time. On each turn a model picks one tool, such as "get 4 logs" or "come back", the game runs it, and the result goes into the mission's log for the next turn to read. Most turns go to a cheap model. The strong one is called again only when something goes wrong. The game, not the model, decides when the request is done.

The pieces:

- **The front desk** (`agent/FrontDesk.java`). Every sentence for the helper, whether it names the helper or is a plain command such as `get me 5 diamonds`, gets one turn from the cheap model, which picks the code to run. That turn answers a question, reports status, inventory or what is around, runs an instant command (come, give, stop, pause, resume, protect, allow, watch, back), starts a plain get, starts a mission, or adds to the running one. `/minegoon ask <sentence>` does the same from the console. Three kinds skip the model. A `!` line runs that command exactly as typed, which is how the lab tests each piece of code on its own. A plain stop, pause, resume or come acts at once, so the brakes never wait on a model. With no key, plain commands run as code, as before. The old chat parser (`IntentParser`) is gone.
- **Missions** (`agent/MissionRunner.java`, `jobs/MissionBoard.java`). A mission is a row in the `missions` table: the request, the plan, and a log with one line for each tool call and its result. Notes go in the log as well: a death, a restart, the player adding something. Every turn gets a short briefing built fresh from that row: the request, the plan, the log, where the helper is and what it holds, and the turn count. It never gets a chat history. So each turn costs about the same, and a mission carries on after a restart.
- **Which model takes the turn.** The planner model (`openrouter.planner-model`) takes it when there is no plan, the last call failed, or there is a new note. Otherwise the desk model (`openrouter.desk-model`) does.
- **The tools wrap what the helper can already do** (`agent/MissionTools.java`): `get_items`, `bring_back`, `give`, `come_to`, `sleep`, `fight`, `plan_preview`, `look_around`, `inventory`, `say`, plus `write_plan`, `finish` and `give_up`. `get_items` runs the same task code as `!get`. A mission's tasks keep what they get, and `bring_back` hands it over.
- **Search orders.** `get_items` can name the ways to search (`cliff`, `peak`, `cave`, `cavern`, `dig`, `roam`) and the biomes to search in. These go before the lessons and the knowledge file. Being ordered is now the only way the helper strip mines (`dig`) for something.
- **The game checks "done".** The plan says what done looks like: holding so many of an item, or standing within so many blocks of a player (for a console request, of the spot where it was asked). `finish` is refused until those are true.
- **Limits** (`agent:` in `config.yml`): 40 turns, 12 planner calls, 90 minutes, and one tool failing the same way twice. Each one stops the mission, and the helper says why.
- **Stop, pause, come, death and restarts** all reach the mission. If a `get_items` was running when the server stopped, its task resumes. Any other call that was running is marked interrupted, and the planner decides what to do next.
- **Logs.** Every turn writes an `agent` event with the model, the tool, its arguments, the result, the tokens and the cost. `/minegoon results` lists recent missions with their turns, planner calls and cost. `results.jsonl` gets a line for each mission and each desk turn.
- **The lab.** `scripts/long-tasks.sh N agent` says five requests to the helper, and runs the typed gets for the same work next to them (see `05-long-tasks.md`). It needs the OpenRouter key in the lab's `config.yml`.

Changed from the plan while building:

- `bring_back` has no destination. Like `!get`, it hands the items to whoever asked.
- "Done" is one list of checks for the whole request, not one check per step.
- `give_up` was added, so the planner can stop a request it cannot do and say why.
- The desk has its own `get` tool for a request for one item, so a simple request costs one cheap call and no planner call.

Next for this phase: the first agent lab pass. After that, new abilities come in as new tools: opening chests, placing a block at a spot, following a player. Each one is added only after it passes its own lab test. The loop itself does not change.

### Phase: the model decides

Started December 1, 2026.

The short story: in the agent loop, the model only chose the big steps. Its main tool, `get_items`, handed a whole job to the foreman code, and the foreman made every choice after that. It planned the recipes, chose where to search, ate when it was hungry, dug in at night, packed for deep trips, made better tools, replaced worn ones, and decided what to do after a failure: retry, plan again, try another way, or ask the advice model. The model saw none of that. It only read the result minutes later.

Now the model makes all of those choices. Every script the helper has becomes a tool that does one thing and then stops: walk to a better place to look, mine what is in sight, hunt, make an item from what is held, eat, sleep, dig in, and so on. When a tool stops, its receipt says why: it got the amount, nothing more is in sight, it is out of food, its last pickaxe is nearly broken, its inventory is full, or night has fallen in the open. The model reads that and picks the next tool. The foreman's rules become advice in the model's instructions instead of code.

Code keeps only what has to happen inside a game tick, because the model takes seconds to answer: running from or fighting what attacks, the water-bucket and lava reflexes, and stopping to heal when badly hurt. These also run while the model is thinking, so the helper is never left standing still with no guard. Code also keeps the facts: the recipes, the knowledge file, and the checks the game makes before a mission can finish.

The tools a mission gets:

| Group | Tools |
|---|---|
| Looking (does not move) | `inventory` (with uses left on tools), `look_around`, `plan_preview` (the recipe chain from what is held, and where each raw thing is found and what to carry for that trip) |
| Getting things | `explore` (one move toward a better place to look: cliff, peak, cave, cavern, roam, visit, dig, new_ground), `mine`, `hunt`, `farm`, `fill`, `make` (craft and smelt from what is held, with the parts in between) |
| Staying alive | `eat`, `sleep`, `dig_in`, `fight`, `drop`, `recover_items` |
| People | `come_to`, `bring_back`, `give`, `say` |
| Memory | `learn` (where and how something was found, when the knowledge file did not say) |
| The mission | `write_plan`, `finish`, `give_up` |

What goes away: `get_items`, the job board and its tasks, the foreman's choices, the stall watcher, the advice model, and the code-only `!get`. A typed `get 5 diamond` now starts a mission like any other request, so the helper needs an OpenRouter key to work. Without one it still follows, stops, protects, and hands things over. `/minegoon tool <name> <arguments>` runs any one tool by hand with no model, which is how each skill is tested on its own.

Done December 1, 2026. Built and unit tested; it has not had a lab pass yet.

- **The trips stop instead of searching.** `mine`, `hunt`, `farm` and `fill` work on what is in sight and stop with the reason, such as "no more iron_ore in sight" or "I couldn't get to the cow in sight". The searching that used to sit inside them is `explore` (`trips/Prospector.java`), one move per call. A move that has nowhere to go says so.
- **The tools** are in `agent/HelperTools.java`. A tool that gets things reports how many it got and how many are now held, also when it stopped short. `make` refuses up front, and says what to get first, when something must come from the world.
- **The mission instructions** (`agent/MissionRunner.java`) say how the tools work, and give the foreman's old rules as rules of thumb: eat at 14 food or less, replace a tool that is about to break, shelter at night in the open, carry supplies on a deep trip, drop junk when full, go back for items after a death, dig only when asked to.
- **Standing guard while the model thinks.** The model call runs on its own thread while the worker fights back and heals every tick.
- **The briefing** shows the latest 40 lines of the log, and says how many earlier ones were left out.
- **Gone:** the foreman, the job board and its `jobs` and `tasks` tables, the inspector, the stall watcher, the tutor, the advice model, search orders and `get_items`. `allow` zones now belong to a mission and end with it.
- **Deaths** close the running call, add a note with the spot and how long the items last, and count toward the mission's `deaths`. The mission carries on once the helper stands again.
- **Lessons** keep the newest note per thing, at most 64 things. A lesson is saved with `learn`, not counted from wins and misses.
- **The lab.** Typed gets in the long and agent suites are missions now, so every suite but skills and moves needs the OpenRouter key. The one-tool skills (stone, coal, iron, cow, sheep, water) run that tool by hand with `tool`, with no model. A hand-run tool always writes its result line, even when it is cut short. The stand-in models call the new tools.

Changed from the plan while building:

- One tool failing the same way three times in a row stops the mission, not twice: a single miss is now normal, since tools stop as soon as nothing is in sight.
- The limits went up to 300 turns, 60 strong-model calls and 120 minutes, because every step is now a turn.
- The desk's own `get` tool is gone. A one-item request is a mission like any other.

Next:

- A skills pass (`scripts/long-tasks.sh 1 skills`). The one-tool skills need no key, so they show first whether each tool stops cleanly and says why.
- The first agent lab pass (`scripts/long-tasks.sh 1 agent`), with the OpenRouter key in the lab config. Read the briefings of a few missions: whether the model eats, shelters and replaces tools from the rules of thumb, and what one mission costs now that every step is a call.
- If the model forgets a rule of thumb often, the receipt should say it (a "food is low" in every receipt, say), not code taking the choice back.
- Sheep, amethyst, and diamonds, worked on in parallel.
- Then **M0** (the panel switch, yours to do) and the M1 to M4 checks in the table.

### Phase: seeing things, and doing anything

Started December 2, 2026.

The short story: the helper knows how to get items, and almost nothing else. It cannot open a chest, flip a lever, or put a block where it is told, and what it sees is a list of block names. Asked to sort the chests, it would not know there were chests.

One tool per skill would never catch up with everything Minecraft has. So the helper gets three things instead.

1. **Eyes that see things, not blocks.** Code groups the blocks in sight into the things a player would name, each with its exact place. A chest and the chest beside it are one double chest. An item frame showing a diamond above it, a sign on it, or a name given in an anvil is that chest's label. What the helper found inside the last time it opened it is shown as well. Levers, wire, repeaters and pistons near each other are one circuit, each part with its state (on or off, facing which way, what delay). Crops next to each other are one field, with how many are ripe. Everything else in sight is counted by kind. Code only does the geometry, which models are bad at. The meaning, such as "this chest is for diamonds" or "the one with a bit of everything is for miscellaneous", is the model's to work out.
2. **A few verbs that cover nearly everything.** Go to a spot, open a container, put in, take out, right-click a block (with something in hand or not), place a block facing a way, break a block. Sorting chests, lighting a furnace, flipping a lever, opening a door and setting a repeater's delay are all made of these. A scan gives the exact layout of a small box, layer by layer, in the same format a blueprint will use later. That is how the model reads a contraption precisely, and how it will build one.
3. **Know-how as words, not code.** Guides in a data file say how things are done: how storage is usually labelled, how redstone power works, and later the designs of farms. The model reads the guide it needs when it needs it. A new skill is mostly a new guide, not new Java.

Later steps add one kind of verb at a time, each only after its lab test:

- **Building.** A `build` tool that places a blueprint (the scan format) block by block, with scaffolding. Blueprints for common farms and redstone pieces, and the model can save a scan as a new blueprint. Then it builds and checks its own contraptions: build, flip the lever, scan, compare.
- **Creatures.** Shearing, breeding, milking, leads, naming and villager trades: the pieces mob farms and iron farms need.
- **Watching a circuit over time.** Sampling a circuit's states for some ticks, so clocks and timers can be checked.

Done December 2, 2026. Built, unit tested, and checked in the lab (see the next phase).

- **`survey`** (`world/Scene.java` groups, `world/Surveyor.java` reads the world). It looks at every block within 12 blocks of the eyes that has a clear line of sight, and says, in sections: storage, workstations, circuits, crops, beds, doors and gates, loose signs and frames, and a count of every other block with the nearest one. A label goes to the container it hangs on first, then one it sits right above, then one it is beside. States are in words: lit, on or off, power 7, facing north, delay 2, open, extended, ripe. Each circuit and field gives the box around it, ready to hand to `scan`.
- **`scan`** (`world/Layout.java`). The exact blocks in a box of up to 32 along a side and 4096 in all: a key from letters to full block states (`repeater[delay=2,facing=east,...]`), then one grid per height. Air is `.`, and a block the helper cannot see from where it stands is `?`, so it never claims to know what is behind a wall.
- **The hand verbs** (`trips/Handiwork.java`): `go_to`, `open`, `put`, `take`, `use_block`, `place_block`, `break_block`. Each walks within reach first. `open`, `put` and `take` open the container the way a player does, with a click, so loot chests fill and a chest with a block on top stays shut. What a container held is remembered (`world/ContainerMemory.java`) and shown by later surveys with how long ago it was opened. `use_block` empties the hand unless told what to hold, so a click works the block and never places something by accident, and it says the block's state before and after.
- **Placing facing a way.** Some blocks take their direction from where the player looks (pistons, repeaters, stairs), others from the face that was clicked (hoppers, logs, wall torches). `place_block` tries the likely look and clicked face in turn, checks the block's real state, and breaks a wrong one back up to try again, at most 4 times.
- **Guides** (`resources/guides.yml`, `knowledge/Guides.java`): storage, facing, redstone, building, farms. The facts were checked against the Minecraft wiki. One that is easy to get wrong: a repeater's `facing` points at its input, the opposite of where the player looked.
- **Instructions.** A request that is not about getting items starts with `survey` and a guide instead of `plan_preview`.

Changed from the plan while building:

- Scan symbols are separated by spaces and never run out (`a` to `Z`, then `a1`, and on), so a box with many kinds of blocks is never refused.
- Container memory lasts until the server stops, not across restarts. Players change containers anyway, so each memory shows its age.
- `put` needs an item named. "Put everything" would empty the helper's tools and food into the chest.
- Furnaces, brewing stands and the like are worked with `use_block` and `make`, not `put` and `take`, because their slots mean different things.

The lab checks it listed next (sorting, `place_block` facing) are done; see the next phase.

### Phase: building, creatures, watching, and when the model runs again

Started and done December 2, 2026. This finishes the redesign.

The short story: the helper could see things and use its hands, but it could not build a contraption from a design, could not touch an animal, and could only take one look at a circuit, not watch it run. The model also had no way to hear about something new while a tool was running: a long walk ran to the end even if the player changed their mind halfway, and whatever the helper did on its own along the way (fighting a zombie, stopping to heal) was never mentioned.

Now the helper builds from blueprints and checks its own work, works with animals and villagers, and can watch a circuit tick by tick. A tool call stops when the player adds to the request or when it runs too long, and its receipt says what it got so far and what the helper did on its own meanwhile. All of it was tested on a real Paper server, first one tool at a time and then in whole missions with the model choosing every step.

- **Building** (`world/Blueprint.java`, `knowledge/Blueprints.java`, `trips/Handiwork.java`). A blueprint is the `scan` format: a key and one grid per layer, read from its low north-west corner. `build` checks the helper holds everything first ("needs 2 more repeater; nothing was built"), then places solid blocks before the ones that hang on them, lowest layer first. Each block is checked against the blueprint's facing and shape, and set states such as a repeater's delay are clicked until they match. Cells that are `.` or `?` are left alone. `blueprints` lists the library (`resources/blueprints.yml`: a lever lamp, an observer clock, a hopper into a chest), and `save_blueprint` keeps a scanned box as a new one (in `blueprints.json`, up to 64).
- **Creatures** (`world/Creatures.java`, `trips/Herder.java`). `survey` lists creatures in sight with what matters: baby, sheared or has wool, in love, tame, on a lead, named, a villager's job and level. `use_creature` clicks the nearest ones of a kind with an item: shears, wheat, a bucket, a lead, a name tag. A click counts only if the creature or the inventory changed, so shearing a sheared sheep is not reported as done. `trade` lists a villager's offers or buys one.
- **Watching** (`world/Timeline.java`). `watch` samples a box every tick for up to 200 ticks, optionally after clicking something, and says what changed on which tick. A clock is summed up by its beat ("observer at 1 -60 6 every 6 ticks") instead of 200 lines.
- **When the model runs again** (`trips/Guard.java`, `trips/Diary.java`, `trips/Retreat.java`). Three triggers on top of "after every tool call":
  - A player's note (`amend_mission` at the front desk) stops the running tool at its next check, and the planner takes the next turn.
  - Each tool call has a time cap (`agent.max-tool-minutes`, 10 by default). At the cap the call stops and says what it has gained so far, for the model to decide whether to go on.
  - What the helper did by itself during a call is written in a short diary and added to the receipt: "Meanwhile, on its own: fought off Zombie; stopped to heal."

  A call stopped by a note or by the cap is an ok receipt, not a failure: it did what it was asked until it was stopped on purpose. Stops for trouble, such as "my last tool for this broke", are still failures.

Found and fixed while testing with the model:

- The helper broke a player's fence on the way into a pen. Its record of "blocks I placed" kept only positions, so a fence the player built where the helper once put a block counted as the helper's own. The record now keeps the block type too, and a cell is the helper's only while that block is still there.
- There was no way through a gate or door except digging under or breaking it. Walks now open wooden doors and gates and shut them again behind, if the helper was the one who opened them.
- Pressed against a fence post, the helper's position was the post's own cell, so every walk failed. It now starts from the open cell its body is actually in.
- Time-cap stops used to count as failures, so three of them in a row ended the mission as "failed 3 times the same way".

Tests:

- `scripts/bench.py <data dir>` runs 18 tool checks against a bench server with no model: survey, containers, levers and repeaters, watch, the three blueprints and a saved one, shearing, leads, naming, milking, breeding, trading, facing, break safety, gates and doors. All pass.
- `scripts/missions.py <data dir> [names]` runs whole missions with the model through `/minegoon ask`, the same path as chat, and checks the world afterwards. All five pass: sorting a messy chest into labelled storage (about $0.13), building a delayed lamp and watching it light (about $0.16), shearing sheep and breeding cows in a gated pen (about $0.12), a note stopping a walk under way (about $0.14), and the time cap stopping a long wait (about $0.09). The bench config sets the cap to 1 minute so the last one finishes quickly.

Next:

- Mob farm and iron farm blueprints, and a guide for each, built and checked with `watch` the way the lamp was.
- Building larger things needs scaffolding for overhangs; `build` today needs every block to have something to go against.
- The panel switch (M0) and the M1 to M4 checks on the real world.

### How to run it

- Build: `cd server && ./gradlew build`. The jar is `server/build/libs/minegoon-0.1.0.jar`. Gradle fetches Java 25 itself if needed.
- Practice: `scripts/practice.sh 10 5 diamond` (needs an OpenRouter key) builds, boots the Docker server on `127.0.0.1:25565`, runs 10 trips, and saves one line per trip under `scripts/results/`. `FRESH=1` regenerates the world from the fixed seed. The script sets the time to day before each trip so runs are comparable.
- Console: `/minegoon get|status|inventory|stop|pause|resume|come|give|protect|allow` mirror the chat commands, including the plain wording (`/minegoon get me a few diamonds`). `inventory` from the console prints the contents instead of opening a window. `/minegoon plan` prints the current mission's plan. `/minegoon tool <name> [json]` runs one of the helper's tools by hand, with no model, such as `tool plan_preview {"item": "diamond", "count": 5}`. `/minegoon ask <sentence>` sends a sentence to the front desk as if said in chat. `/minegoon results` lists recent missions. `/minegoon reset` (practice only, `lab: true`) sends the helper back to spawn empty-handed.
- Bench: `scripts/bench-server.sh <data dir> flat` runs a local Paper server on a flat world with the remote console on `127.0.0.1:25575`. `scripts/bench.py <data dir>` runs the tool checks against it, and `scripts/missions.py <data dir>` the whole missions (needs `OPENROUTER_API_KEY`).
- Model calls: put the OpenRouter key in `plugins/Minegoon/config.yml` on the server. Without it, the helper still comes, gives, protects, and lets you watch, but `get` and other sentences do nothing: every piece of work is a mission, and a model decides each step.

### What changed from the plan while building

- **Plain sentences are commands.** `get me 5 diamonds`, `come here`, `protect this area`, and the other command words work in chat with no `!`. With a key they go to the front desk first (see "Phase: the agent loop"); without one they run as code. `grab`, `fetch`, and `bring` mean get. A line that is just chatting, such as `come look at this`, is left alone. Naming the helper still sends anything that is not already a command to the model.
- **A knowledge file after all.** The first build had no depth table: it only looked around and wandered. That found iron and diamonds near spawn but fell apart elsewhere. `knowledge.yml` now lists, for each thing, the heights and biomes it shows up in and the moves to look for it, in the order a player would try them. Diamonds and amethyst also have a kit (an iron pickaxe, an axe, a shield, food, blocks) that is gathered before going down the caves.
- **No x-ray.** Those searches only keep a block the helper can see: an open face, and a clear line from its eyes to the air or water in front of that face. It will not tunnel toward a vein hidden in stone. Once it breaks a block, the next scan can see whatever that opened.
- **Recipes from the server, not `minecraft-data`.** `minecraft-data` lags new versions; the server's own recipe list cannot. The cobblestone note below still holds: the planner asks for "any cobblestone", whose source is mining stone or deepslate.
- **Planner tries ways in order.** Cost guesses alone picked a diamond pickaxe as the cheapest way to mine diamonds, which needs diamonds. The planner now tries ways cheapest first and backs out of any that needs the thing it is making.
- **The model decides every step** (December 1, 2026; see "Phase: the model decides"). Before that, code retried, replanned and planned around a dry source by itself, and a model was asked only for new ideas.
- **Deliveries for console tasks** go to where the helper stood when the task was given.
- **Inventory peek.** `!inventory` opens a live copy of the helper's inventory. Clicks are refused, and the window keeps up while it stays open. The console gets the same contents as text.

### What is code, and what is a model

Since December 1, 2026: the model makes every decision, and code does the things that need no judgment or cannot wait.

The model decides:

- The plan, and a new one when the old one no longer fits.
- Where to look: which `explore` move, in which biome, and when to try new ground.
- When to eat, sleep, dig in for the night, make a better or a spare tool, drop junk, and what to carry before a deep trip.
- What to do after a tool stops short, after a death, and when to give up.

Code knows and does:

- Where raw items come from: ores, logs, grass (wheat seeds), ripe crops, cows and the other passive animals, skeletons (bones, arrows), spiders (string), zombies (carrots and potatoes). `plan_preview` reads this out to the model.
- The steps of a craft or a smelt, the crafting table and furnace included (`make`). A water or lava bucket is a right-click on a source block (`fill`). Wheat can be harvested ripe, or grown with a hoe, seeds and bone meal (`farm`).
- Anything that cannot wait seconds for a model: running from or fighting what attacks, the water-bucket and lava reflexes, and waiting to heal when badly hurt. These also run while the model is thinking.
- The checks: a tool stops and says why when it cannot go on, and `finish` is refused until the game confirms the plan's checks.

Still not scripted, because they are a judgment or a different kind of action: building a shelter, fishing, and killing creepers for gunpowder. Opening chests, flipping levers and placing a block at a spot are the hand verbs since December 2, 2026, and building from blueprints, animals and villager trades are tools since the same day. A creeper chase that just walks up and hits it blows the helper up.

### Known gaps

- It wears armor and shelters at night, but it still dies underground on diamond trips, and the trip back up from y=-59 often fails.
- One unexplained jump was seen early on: a run finished seconds faster than walking allows. It has not happened again in later traced runs, and was likely leftover items near spawn, which `reset` now clears. Watch for it.

## Notes for whoever starts M0

- Follow the panel steps in "Server software" above. Backup to your Mac first. Decline any new-world or reset prompt. Do not select Paper 26.2.
- After you and your girlfriend have both joined, write the result in the M0 status cell, including the Paper build number the panel installed.
- The plugin is already built; after M0, upload `minegoon-0.1.0.jar` to `plugins/` on Apex only once the M1 to M4 checks pass locally. Back up the world first.
- The planner translates item names into block names. Ask for `stone`, not `cobblestone`. In Mine AI MCP's client, asking for cobblestone sent the bot to a dungeon. `server/planner/Sources.java` keeps that translation.
