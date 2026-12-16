# Agent notes

## Apex (owner play only — do not deploy)

**Never deploy to Apex** (`infra/apex/deploy.sh`) unless the owner **explicitly** asks for it in that conversation. Apex is for the owner's own play when he wants to try a build — not for the fix-loop or automated agent workflow.

**Task testing and fix-loop runs happen on agents-1 only.** Push fixes to the working branch (`cursor/per-task-testing-8d44` or whatever the pass uses). The agents-1 runner (`infra/agents/run-task-pass.sh`) pulls the branch and **builds the plugin jar locally** (`./gradlew build` via the harness) before each pass.

If the owner later asks to deploy to Apex: credentials live in `/cursor/stores/user/minegoon/apex.env` (`APEX_FTP_*`) and `APEX_FTP_PASSWORD`; `infra/apex/deploy.sh --show` shows what is live. Paper only loads plugins at startup, so the owner restarts from the Apex panel (agents cannot pass Cloudflare).