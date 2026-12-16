from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class Moment:
    at: int  # seconds since trip start
    kind: str
    detail: str


def detect(
    *,
    outcome: str,
    reason: str,
    deaths: int,
    stood_still: str,
    events: list[dict],
    timeline: list[dict],
    goal_item: str,
    goal_count: int,
) -> list[Moment]:
    """Pick failure moments worth a snapshot and clip, earliest first."""
    moments: list[Moment] = []
    seen: set[tuple[str, int]] = set()

    def add(at: int, kind: str, detail: str) -> None:
        bucket = max(0, at // 5 * 5)
        key = (kind, bucket)
        if key in seen:
            return
        seen.add(key)
        moments.append(Moment(bucket, kind, detail))

    if stood_still:
        add(_still_at(timeline), "stood_still", stood_still)

    for event in events:
        kind = event.get("kind", "")
        detail = event.get("detail", "")
        at = event.get("at", 0)
        if kind == "failed":
            add(at, "failed_step", detail)
        elif kind == "died":
            add(at, "death", detail or "died")

    for index in range(1, len(timeline)):
        prev = timeline[index - 1]
        current = timeline[index]
        at = int(current.get("at", 0))
        if _health_drop(prev, current):
            add(at, "health_drop", f"health {prev.get('health')} -> {current.get('health')}")
        if deaths and _maybe_death(prev, current):
            add(at, "death", "health hit zero")

    if outcome in ("timeout", "crash", "paused"):
        end = int(timeline[-1]["at"]) if timeline else 0
        add(end, outcome, reason or outcome)

    stall = _slow_no_progress(timeline, goal_item, goal_count)
    if stall:
        add(stall[0], "no_progress", stall[1])

    if not moments and outcome not in ("done",) and reason:
        end = int(timeline[-1]["at"]) if timeline else 0
        add(end, "outcome", reason)

    moments.sort(key=lambda moment: moment.at)
    return moments[:6]

def _still_at(timeline: list[dict]) -> int:
    block = None
    run_start = 0
    worst = 0
    for point in timeline:
        at = int(point.get("at", 0))
        current = point.get("block")
        if current and current == block:
            if at - run_start > worst:
                worst = at - run_start
        else:
            block = current
            run_start = at
    return max(0, run_start)

def _health_drop(prev: dict, current: dict) -> bool:
    before = prev.get("health")
    after = current.get("health")
    if before is None or after is None:
        return False
    return before - after >= 4

def _maybe_death(prev: dict, current: dict) -> bool:
    after = current.get("health")
    return after is not None and after <= 0 and (prev.get("health") or 1) > 0

def _slow_no_progress(timeline: list[dict], goal_item: str, goal_count: int) -> tuple[int, str] | None:
    if len(timeline) < 8:
        return None
    have_key = f"have_{goal_item}" if goal_item else "have"
    start = timeline[0].get(have_key, timeline[0].get("have"))
    last_change = 0
    last_block = timeline[0].get("block")
    moved = False
    for point in timeline:
        at = int(point.get("at", 0))
        have = point.get(have_key, point.get("have"))
        if have != start:
            start = have
            last_change = at
        if point.get("block") != last_block:
            moved = True
            last_block = point.get("block")
    if not moved:
        return None
    end = int(timeline[-1]["at"])
    if end - last_change < 90:
        return None
    final_have = timeline[-1].get(have_key, timeline[-1].get("have"))
    if final_have is not None and goal_count and final_have >= goal_count:
        return None
    return last_change + 45, f"busy for {end - last_change}s without more {goal_item} ({final_have}/{goal_count})"