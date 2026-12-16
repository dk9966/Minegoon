from __future__ import annotations

import os
import sys
from pathlib import Path

try:
    from .plans import CATALOG
except ImportError:  # run as a script: python3 scripts/task_testing/plans_gate.py
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from plans import CATALOG


def plans_status() -> dict:
    import yaml

    raw = yaml.safe_load(CATALOG.read_text()) or {}
    status = raw.get("plans_status")
    return status if isinstance(status, dict) else {}


def loop_allowed() -> bool:
    if os.environ.get("TASK_TEST_LOOP_ALLOWED") == "1":
        return True
    return bool(plans_status().get("ready"))


def require_fix_loop_allowed() -> None:
    """Block live task-test passes until the plans agent merges the final list and estimates."""
    if loop_allowed():
        return
    status = plans_status()
    waiting = status.get("waiting_for") or (
        "Plans agent: finalize task list, route plans, and expected_sec in catalog.yaml, "
        "then set plans_status.ready: true"
    )
    print(
        "Task test loop is gated: plans and estimates are not merged yet.\n"
        f"  {waiting}\n"
        "  Tooling work (validate, unit tests, judge code) may continue.\n"
        "  To run passes after owner sign-off: set plans_status.ready: true in catalog.yaml "
        "or export TASK_TEST_LOOP_ALLOWED=1 for one run.",
        file=sys.stderr,
    )
    sys.exit(2)


def validate_note() -> str | None:
    if loop_allowed():
        return None
    return "plans_status.ready is false — live task-test passes are blocked (see docs/08-task-test-fix-loop.md)"


if __name__ == "__main__":
    if loop_allowed():
        sys.exit(0)
    require_fix_loop_allowed()