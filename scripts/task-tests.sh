#!/usr/bin/env bash
# Per-task harness: plans, 3x repeats, visual review. See harness/task-plans/README.md.
#
#   scripts/task-tests.sh list [--group dragon] [--all]
#   scripts/task-tests.sh [pass-id] [task,task,...] [--group dragon] [--step id]
#   scripts/task-tests.sh list
#   scripts/task-tests.sh quick
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 -u "$root/scripts/task_tests.py" "$@"