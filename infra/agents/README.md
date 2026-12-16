# agents-1 (Hetzner) task-test runner

Owner box: Java 25, Xvfb, ffmpeg; repo at `/srv/agents/repos/Minegoon`; artifacts under `/srv/agents/runs/minegoon/`.

```bash
export OPENROUTER_API_KEY=...
export FIX_LOOP_CHANGES="Describe fixes landed before this run"
cd /srv/agents/repos/Minegoon
git checkout cursor/per-task-testing-8d44   # or main after merge
infra/agents/run-task-pass.sh loop-1 quick
infra/agents/run-task-pass.sh loop-2 stone-pick,iron
```

One pass at a time, `nice 10`, ~6 GB memory cap. Premium judge and fix-loop doc update run automatically when enabled.

Fix-loop agents: read `harness/task-plans/FIX-LOOP-AGENT.md` — research wiki/speedrun strats before diagnoses and fixes; premium judge may revise plans/caps/code without owner approval.

**Do not run** until `harness/task-plans/catalog.yaml` has `plans_status.ready: true` (plans agent merged) unless `TASK_TEST_LOOP_ALLOWED=1` for an owner-waived run.

Cloud agents without Tailscale/SSH to agents-1 cannot reach this host; they should commit harness changes and document **Pass … (pending agents-1)** in `docs/08-task-test-fix-loop.md`.