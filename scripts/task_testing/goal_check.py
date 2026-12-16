from __future__ import annotations

import re
from typing import Any, Callable

# Lane requests come from the console, so "bring back" throws the items on the ground
# and the helper says "Here you go: 1 jungle_log." Those count toward the goal.
_DELIVERED = re.compile(r"Here you go: (\d+) ([a-z0-9_]+)")


def _is_log(name: str) -> bool:
    return name.endswith("_log") and not name.startswith("stripped_")


def _delivered(record: dict[str, Any], matches: Callable[[str], bool]) -> int:
    total = 0
    for line in record.get("chat") or []:
        found = _DELIVERED.search(str(line))
        if found and matches(found.group(2)):
            total += int(found.group(1))
    return total


def inventory_goal_problem(*, item: str, count: int, impossible: bool, record: dict[str, Any]) -> str:
    """Empty string means the step passed; otherwise a short reason."""
    outcome = str(record.get("outcome") or "").lower()
    if impossible:
        return "" if outcome == "blocked" else f"expected blocked, got {outcome}"
    if outcome != "done":
        return f"outcome {outcome}"
    inventory = record.get("inventory") or {}
    if item == "log":
        # "log" is a route-plan family name: any (unstripped) log counts.
        matches: Callable[[str], bool] = _is_log
        have = sum(int(n) for name, n in inventory.items() if _is_log(name))
    else:
        matches = lambda name: name == item  # noqa: E731
        have = int(inventory.get(item, 0))
    delivered = _delivered(record, matches)
    if have + delivered < count:
        return f"have {have}/{count} {item}" + (f" (delivered {delivered})" if delivered else "")
    return ""
