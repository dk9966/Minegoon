# Fix-loop agent (judge + fixer)

Autonomous loop on **agents-1** (`infra/agents/run-task-pass.sh`). Owner rules in `catalog.yaml`, `route-plans.yml`, and chat are **guidance** — do not pause for owner approval. The **premium judge** and the **fixing agent** may revise task splits, estimates, caps, plans, harness YAML, and plugin code when trip evidence supports it.

## Research before you decide (required)

Before diagnosing root cause or landing a fix, **look up how skilled survival players and speedrunners actually do the task**. Do not guess from priors alone.

**Fixer (code/plan agent)** — use WebSearch / WebFetch / repo reads in the environment:

- [Minecraft Wiki](https://minecraft.wiki/) (mechanics, spawning, structures, items)
- Speedrun and strat writeups (e.g. fortress **pie-ray** via F3 profiler block entities, stronghold **eye-of-ender triangulation**, piglin barter in gold, blaze spawner behavior)
- Reference implementations when relevant (e.g. community RSG / fortress-finding bots — read their procedure before mirroring signals in Minegoon)
- Minegoon docs: `docs/05-long-tasks.md`, `docs/07-route-plans.md`, `knowledge.yml`, `route-plans.yml`

**Premium judge (OpenRouter)** — in the same turn as the judgment, state what the standard strat is, cite sources by name/URL in `research_notes` and `sources`, then tie `root_cause` and `fix_proposal` to that research and the trip evidence.

Document in **`docs/08-task-test-fix-loop.md`** (diagnosis + fixes applied):

- What you looked up and the takeaway (one short paragraph or bullets with links)
- How the change matches player/speedrunner practice and the failure evidence

## Authority

- **Premium judge** may recommend changing estimates, caps, step boundaries, or `where`/`fallback` text in `route-plans.yml`, not only Java/Python.
- **Fixer** implements judge output plus obvious harness issues (`bad_setup`, cap kills, vision flags). **Commit and push** to the pass branch; do **not** deploy to Apex (see `AGENTS.md`). The owner or agents-1 runs the next pass id; agents-1 builds the plugin from that checkout.
- Only stop for a **true blocker**: missing `OPENROUTER_API_KEY`, agents-1 / Hetzner unreachable — state the blocker exactly once; do not ask the owner to confirm normal loop decisions.

## Per-pass report (automatic)

`document-pass` appends pass rate, actual vs estimate, premium judge summary, and `FIX_LOOP_CHANGES` to `docs/08-task-test-fix-loop.md`.