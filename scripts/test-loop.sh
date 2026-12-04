#!/usr/bin/env bash
# The automated test and critique loop. See docs/07-test-loop.md.
#
#   scripts/test-loop.sh <command> [args]
set -euo pipefail
root="$(cd "$(dirname "$0")" && pwd)"
cd "$root"
exec python3 -u -m lab "$@"
