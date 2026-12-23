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


SPAWN_BLOCK = (-32, -48)


def _count(record: dict[str, Any], name: str) -> int:
    inventory = record.get("inventory") or {}
    if name == "any_sword":
        matches = lambda n: n.endswith("_sword")  # noqa: E731
    elif name == "log":
        matches = _is_log
    else:
        matches = lambda n: n == name  # noqa: E731
    have = sum(int(c) for n, c in inventory.items() if matches(n))
    return have + _delivered(record, matches)


def _last_block(record: dict[str, Any]):
    for point in reversed(record.get("samples") or []):
        if point.get("block"):
            return point["block"]
    return None


def _normalize_dimension(name: str) -> str:
    low = name.lower()
    if "nether" in low:
        return "nether"
    if "end" in low:
        return "the_end"
    return "overworld"  # lane worlds such as run_a


def _dimensions(record: dict[str, Any]) -> list[str]:
    return [_normalize_dimension(str(p.get("dimension"))) for p in record.get("samples") or [] if p.get("dimension")]


_MILESTONE = re.compile(r"\[harness\] milestone:([a-z0-9_]+)")
_HARNESS_CHECK = re.compile(r"\[harness\] check:([a-z0-9_]+)")


def _harness_checks(record: dict[str, Any]) -> set[str]:
    found: set[str] = set()
    for line in record.get("chat") or []:
        m = _HARNESS_CHECK.search(str(line))
        if m:
            found.add(m.group(1))
    return found


def _milestones(record: dict[str, Any]) -> set[str]:
    found: set[str] = set()
    for line in record.get("chat") or []:
        m = _MILESTONE.search(str(line))
        if m:
            found.add(m.group(1))
    return found


def done_spec_problem(spec: dict[str, Any], record: dict[str, Any]) -> str:
    """Check a route-plan done condition that is not a plain inventory count."""
    outcome = str(record.get("outcome") or "").lower()
    kind = spec.get("kind")
    if kind == "deliver_near":
        item = str(spec.get("item", ""))
        need = int(spec.get("count", 1))
        radius = int(spec.get("radius", 8))
        delivered = _delivered(record, lambda name: name == item)
        if delivered < need:
            return f"delivered {delivered}/{need} {item} (need Here you go chat line)"
        samples = [p for p in record.get("samples") or [] if p.get("block")]
        if len(samples) < 2:
            return "no position samples for delivery spot"
        start = samples[0]["block"]
        end = samples[-1]["block"]
        start_dist = max(abs(end[0] - start[0]), abs(end[2] - start[2]))
        if start_dist > radius:
            return f"ended {start_dist} blocks from start after delivery (radius {radius})"
        return ""
    if kind == "harness_check":
        want = str(spec.get("id", ""))
        got = _harness_checks(record)
        spoofed = [
            call for call in record.get("calls") or []
            if str(call.get("tool")) == "say" and "check:" in str(call.get("args", "")).lower()
        ]
        if spoofed:
            return f"harness check {want} line came from the say tool, not the game; outcome {outcome}"
        if want in got:
            return ""
        return f"harness check {want} not emitted (chat has {', '.join(sorted(got)) or 'none'}); outcome {outcome}"
    if kind == "milestone":
        want = str(spec.get("id", ""))
        got = _milestones(record)
        spoofed = [
            call for call in record.get("calls") or []
            if str(call.get("tool")) == "say" and "milestone" in str(call.get("args", "")).lower()
        ]
        if spoofed:
            # The mission model's say tool can print any text in the helper's chat;
            # a milestone line it wrote itself proves nothing.
            return f"milestone {want} line came from the say tool, not the game; outcome {outcome}"
        if want in got:
            return ""
        return f"milestone {want} not emitted (chat has {', '.join(sorted(got)) or 'none'}); outcome {outcome}"
    if kind == "unsupported":
        return f"goal not verifiable by harness ({spec.get('why')}); outcome {outcome}"
    if kind == "items":
        if outcome != "done":
            missing = [n for n in spec["needs"] if _count(record, n["item"]) < n["count"]]
            if missing:
                return f"outcome {outcome}"
        missing = [
            f"{n['item']} {_count(record, n['item'])}/{n['count']}"
            for n in spec["needs"]
            if _count(record, n["item"]) < n["count"]
        ]
        return ("missing " + ", ".join(missing)) if missing else ""
    if kind == "y_at_most":
        blocks = [p["block"] for p in record.get("samples") or [] if p.get("block")]
        if not blocks:
            return "no position samples"
        low = min(b[1] for b in blocks)
        return "" if low <= int(spec["y"]) else f"lowest y {low}, need <= {spec['y']}"
    if kind == "dimension":
        dims = _dimensions(record)
        want = str(spec["dimension"])
        if not dims:
            return "dimension unknown"
        return "" if want in dims else f"never in {want} (saw {', '.join(sorted(set(dims)))})"
    if kind == "home_with":
        have = _count(record, spec["item"])
        if have < int(spec["count"]):
            return f"have {have}/{spec['count']} {spec['item']}"
        block = _last_block(record)
        if not block:
            return "no position samples"
        dist = max(abs(block[0] - SPAWN_BLOCK[0]), abs(block[2] - SPAWN_BLOCK[1]))
        if dist > int(spec.get("radius", 8)):
            return f"ended {dist} blocks from spawn"
        # Surface spawn: horizontal-only was a false pass when the helper stayed deep under spawn.
        if block[1] < 45:
            return f"ended at y {block[1]}, need to be near the surface (y >= 45)"
        blocks = [p["block"] for p in record.get("samples") or [] if p.get("block")]
        first = blocks[0]
        start = max(abs(first[0] - SPAWN_BLOCK[0]), abs(first[2] - SPAWN_BLOCK[1]))
        if start <= int(spec.get("radius", 8)):
            # fix-loop-3 diamond_return__0: setup put it at spawn holding the 3 diamonds,
            # so the goal was already met before the helper did anything. Trip-setup can
            # also spiral a bad 0,0 column toward spawn, so any start inside the radius
            # is a setup artifact, however long the trip ran.
            return f"start state already met goal (started {start} blocks from spawn with {have} {spec['item']}): setup artifact"
        return ""
    return f"unknown done spec {kind}"
