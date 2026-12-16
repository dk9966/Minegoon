from __future__ import annotations

from typing import Any


def inventory_goal_problem(*, item: str, count: int, impossible: bool, record: dict[str, Any]) -> str:
    """Empty string means the step passed; otherwise a short reason."""
    outcome = str(record.get("outcome") or "").lower()
    if impossible:
        return "" if outcome == "blocked" else f"expected blocked, got {outcome}"
    if outcome != "done":
        return f"outcome {outcome}"
    have = int((record.get("inventory") or {}).get(item, 0))
    if have < count:
        return f"have {have}/{count} {item}"
    return ""