# Agent notes

## Deploy to Apex after every change

Unless the user says not to, every change to the plugin ends with it live on the
Apex server, after the tests pass. Features often wait on open branches, so the
live jar is usually several branches merged. Build on top of what is live, not on
`main` alone, or the deploy takes those features away.

1. `infra/apex/deploy.sh --show` prints the commit that is live and the feature
   commits in it.
2. In a scratch worktree, check out that commit and merge your branch into it.
   Resolve conflicts so both sides keep working.
3. Push the result to its own branch, so the live jar can always be rebuilt.
4. Run `infra/apex/deploy.sh` from that worktree. It builds, swaps the jar in,
   keeps the old one as `minegoon.jar.prev`, and records what went live.
5. Tell the user to restart the server from the Apex panel. Paper only loads
   plugins at startup, and the panel is behind a Cloudflare check agents cannot pass.

The FTP password is the `APEX_FTP_PASSWORD` secret. The host and user are in
`/cursor/stores/user/minegoon/apex.env`, kept out of this public repo.
