# agents-1 (Hetzner) task-test runner

Owner box: Java 25, Xvfb, ffmpeg; repo at `/srv/agents/repos/Minegoon`; artifacts under `/srv/agents/runs/minegoon/`.

**No Docker:** agents-1 runs Paper via the lab-cache **docker shim** (Paper 26.3 on Java 25 + RCON). It lives at `/srv/agents/runs/minegoon/lab-cache/docker`; `launch-pass.sh` prepends that directory to `PATH` before task tests. Cloud agents cannot commit the shim binary; keep harness RCON/`long_tasks.CONTAINER` compatible with the shim.

```bash
export OPENROUTER_API_KEY=...
export FIX_LOOP_CHANGES="Describe fixes landed before this run"
cd /srv/agents/repos/Minegoon
git checkout cursor/per-task-testing-8d44   # or main after merge
infra/agents/run-task-pass.sh loop-1 quick
infra/agents/run-task-pass.sh loop-2 stone-pick,iron

# General benchmark (building, farming, co-op) alongside route-plan survival steps:
infra/agents/run-task-pass.sh general-1 --group general-suite
scripts/task-tests.sh list --group general-suite
```

One pass at a time, `nice 10`, ~6 GB memory cap. The harness runs `./gradlew build` in `server/` for the plugin jar (no Apex deploy). Premium judge and fix-loop doc update run automatically when enabled.

Fix-loop agents: read `harness/task-plans/FIX-LOOP-AGENT.md` — research wiki/speedrun strats before diagnoses and fixes; premium judge may revise plans/caps/code without owner approval.

**Do not run** until `harness/task-plans/catalog.yaml` has `plans_status.ready: true` (plans agent merged) unless `TASK_TEST_LOOP_ALLOWED=1` for an owner-waived run.

Cloud agents without Tailscale/SSH to agents-1 cannot reach this host; they should commit harness changes and document **Pass … (pending agents-1)** in `docs/08-task-test-fix-loop.md`.