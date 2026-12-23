#!/usr/bin/env bash
# agents-1 wrapper: put the lab-cache docker shim on PATH, then run a task pass.
#   infra/agents/launch-pass.sh <pass-id> [--group general-suite] [quick|full-steps|task,task,...]
set -euo pipefail

PASS_ID="${1:?pass id}"
shift || true

REPO="${REPO:-/srv/agents/repos/Minegoon}"
SHIM_DIR="${SHIM_DIR:-/srv/agents/runs/minegoon/lab-cache/docker}"
if [[ -x "$SHIM_DIR/docker" ]]; then
  export PATH="$SHIM_DIR:$PATH"
fi

cd "$REPO"
exec infra/agents/run-task-pass.sh "$PASS_ID" "$@"