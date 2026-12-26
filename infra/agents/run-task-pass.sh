#!/usr/bin/env bash
# Run a capped task-test pass on agents-1 (Hetzner). One job at a time; ~6 GB memory cap.
#
#   infra/agents/run-task-pass.sh <pass-id> [quick|full-steps|task,task,...]
#
# Expects:
#   REPO=/srv/agents/repos/Minegoon
#   RUNS=/srv/agents/runs/minegoon
#   OPENROUTER_API_KEY (optional; for vision + premium judge)
set -euo pipefail

PASS_ID="${1:?pass id}"
shift || true
MODE=""
EXTRA=()
if [[ $# -gt 0 && "$1" != --* ]]; then
  MODE="$1"
  shift
fi
EXTRA=("$@")
REPO="${REPO:-/srv/agents/repos/Minegoon}"
RUNS="${RUNS:-/srv/agents/runs/minegoon}"
JAVA_HOME="${JAVA_HOME:-$(ls -d /usr/lib/jvm/java-25-* 2>/dev/null | head -1)}"

export PATH="$JAVA_HOME/bin:$PATH"
export VISUAL_REVIEW="${VISUAL_REVIEW:-1}"
export PREMIUM_JUDGE="${PREMIUM_JUDGE:-1}"
export PREMIUM_JUDGE_BUDGET_USD="${PREMIUM_JUDGE_BUDGET_USD:-1.50}"
export FIX_LOOP_RUNNER="agents-1"
export FIX_LOOP_CHANGES="${FIX_LOOP_CHANGES:-}"

mkdir -p "$RUNS/$PASS_ID"
cd "$REPO"
git fetch origin
git pull --ff-only

LOG="$RUNS/$PASS_ID/task-tests.log"
exec > >(tee -a "$LOG") 2>&1

echo "=== pass $PASS_ID mode=$MODE extra=${EXTRA[*]:-} $(date -Is) ==="

if [[ "${TASK_TEST_LOOP_ALLOWED:-}" != "1" ]]; then
  python3 scripts/task_testing/plans_gate.py || {
    echo "Refusing pass: set plans_status.ready in harness/task-plans/catalog.yaml after plans merge," >&2
    echo "or TASK_TEST_LOOP_ALLOWED=1 if owner waived the gate for this run." >&2
    exit 2
  }
fi

# ulimit -v caps virtual address space, which stops the JVM from reserving metaspace
# ("insufficient memory ... Failed to reserve memory for metaspace"). The systemd
# scope MemoryMax=6G below is the real memory cap.
# ulimit -v $((6144 * 1024)) 2>/dev/null || true

quoted_extra=""
if ((${#EXTRA[@]} > 0)); then
  quoted_extra=$(printf ' %q' "${EXTRA[@]}")
fi

# Embed extra args here so systemd-run subshells do not rely on bash arrays (EXTRA[@]).
run_tests_cmd="cd \"${REPO}\" && case \"${MODE}\" in
  quick) scripts/task-tests.sh quick${quoted_extra} ;;
  full-steps) scripts/task-tests.sh \"${PASS_ID}\"${quoted_extra} ;;
  \"\") scripts/task-tests.sh \"${PASS_ID}\"${quoted_extra} ;;
  *) scripts/task-tests.sh \"${PASS_ID}\" \"${MODE}\"${quoted_extra} ;;
esac"

export TASK_PASS_ID="$PASS_ID"
if command -v systemd-run >/dev/null 2>&1 && systemd-run --user --scope true >/dev/null 2>&1; then
  nice -n 10 systemd-run --user --scope -p MemoryMax=6G -p MemorySwapMax=0 \
    bash -c "$run_tests_cmd"
elif command -v systemd-run >/dev/null 2>&1 && systemd-run --scope true >/dev/null 2>&1; then
  nice -n 10 systemd-run --scope -p MemoryMax=6G -p MemorySwapMax=0 \
    bash -c "$run_tests_cmd"
else
  nice -n 10 bash -c "$run_tests_cmd"
fi

scripts/task_tests.py document-pass "$PASS_ID" || true

# Prune old run videos (keep last 14 days)
find "$RUNS" -name '*.mp4' -mtime +14 -delete 2>/dev/null || true

echo "=== done pass $PASS_ID ==="