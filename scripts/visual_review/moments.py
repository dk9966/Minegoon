from __future__ import annotations

import math
import re
from dataclasses import dataclass
from pathlib import Path

from .baselines import record, record_trip, slow_step, trip_median_seconds

_PLACEABLES = ("crafting_table", "furnace", "chest", "barrel")


@dataclass(frozen=True)
class Moment:
    at: int  # seconds since trip start
    kind: str
    detail: str
    waste_score: float = 0.0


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
    task_id: str = "",
    trip_seconds: int = 0,
    baselines_root: Path | None = None,
    sample_seconds: float = 60,
    max_moments: int = 10,
) -> list[Moment]:
    """Moments worth a snapshot: hard failures and inefficient-but-alive behavior."""
    moments: list[Moment] = []
    seen: set[tuple[str, int]] = set()

    def add(at: int, kind: str, detail: str, waste_score: float = 10.0) -> None:
        bucket = max(0, int(at) // 5 * 5)
        key = (kind, bucket)
        if key in seen:
            return
        seen.add(key)
        moments.append(Moment(bucket, kind, detail, waste_score))

    if stood_still:
        add(_still_at(timeline), "stood_still", stood_still, 55)

    for event in events:
        kind = event.get("kind", "")
        detail = event.get("detail", "")
        at = int(event.get("at", 0))
        if kind == "failed":
            add(at, "failed_step", detail, 70)
        elif kind == "died":
            add(at, "death", detail or "died", 80)

    for index in range(1, len(timeline)):
        prev = timeline[index - 1]
        current = timeline[index]
        at = int(current.get("at", 0))
        if _health_drop(prev, current):
            add(at, "health_drop", f"health {prev.get('health')} -> {current.get('health')}", 35)
        if deaths and _maybe_death(prev, current):
            add(at, "death", "health hit zero", 80)

    _path_efficiency(timeline, goal_item, goal_count, add)
    _inventory_waste(timeline, add)
    _event_inefficiency(events, add)
    _slow_steps(events, task_id, baselines_root, add)

    if outcome in ("timeout", "crash", "paused"):
        end = int(timeline[-1]["at"]) if timeline else trip_seconds
        add(end, outcome, reason or outcome, 75)

    stall = _slow_no_progress(timeline, goal_item, goal_count)
    if stall:
        add(stall[0], "no_progress", stall[1], 50)

    if baselines_root and task_id and trip_seconds and outcome == "done":
        trip_base = trip_median_seconds(baselines_root, task_id)
        if trip_base and trip_seconds > trip_base * 1.8:
            add(
                max(30, trip_seconds // 2),
                "slow_success",
                f"finished in {trip_seconds}s vs usual ~{trip_base:.0f}s",
                min(90, (trip_seconds / trip_base) * 20),
            )

    duration = trip_seconds or (int(timeline[-1]["at"]) if timeline else 0)
    for sample_at in _periodic_times(duration, sample_seconds):
        score = 8.0
        if outcome == "done" and baselines_root and task_id:
            trip_base = trip_median_seconds(baselines_root, task_id)
            if trip_base and duration > trip_base * 1.3:
                score = 25.0
        add(sample_at, "periodic", f"timer sample t+{sample_at}s ({outcome or 'running'})", score)

    if not any(moment.kind not in ("periodic",) for moment in moments) and outcome not in ("done",) and reason:
        end = int(timeline[-1]["at"]) if timeline else 0
        add(end, "outcome", reason, 40)

    # Deduplicate by (kind, at) keeping highest score
    best: dict[tuple[str, int], Moment] = {}
    for moment in moments:
        key = (moment.kind, moment.at)
        if key not in best or moment.waste_score > best[key].waste_score:
            best[key] = moment
    ranked = sorted(best.values(), key=lambda moment: (-moment.waste_score, moment.at))
    return ranked[:max_moments]


def update_baselines(
    baselines_root: Path | None,
    task_id: str,
    trip_seconds: int,
    events: list[dict],
) -> None:
    if not baselines_root or not task_id:
        return
    record_trip(baselines_root, task_id, float(trip_seconds))
    for _start, step, seconds in step_timings(events):
        record(baselines_root, task_id, step, float(seconds))


def step_timings(events: list[dict]) -> list[tuple[int, str, int]]:
    timings: list[tuple[int, str, int]] = []
    step_start = 0
    for event in events:
        at = int(event.get("at", 0))
        kind = event.get("kind", "")
        detail = event.get("detail", "")
        if kind == "plan":
            step_start = at
        elif kind == "done":
            timings.append((step_start, detail.strip(), max(1, at - step_start)))
            step_start = at
    return timings


def _periodic_times(duration: int, interval: float) -> list[int]:
    if duration < interval:
        return []
    times: list[int] = []
    at = int(interval)
    while at < duration - interval * 0.4 and len(times) < 4:
        times.append(at)
        at += int(interval)
    return times


def _path_efficiency(
    timeline: list[dict],
    goal_item: str,
    goal_count: int,
    add,
) -> None:
    if len(timeline) < 6:
        return
    have_key = f"have_{goal_item}" if goal_item else "have"
    window = 60
    for start in range(0, len(timeline) - 3):
        t0 = int(timeline[start].get("at", 0))
        chunk = [point for point in timeline[start:] if int(point.get("at", 0)) - t0 <= window]
        if len(chunk) < 4:
            continue
        path_len, net, have_delta = _path_stats(chunk, have_key)
        if path_len < 24:
            continue
        efficiency = net / path_len if path_len else 0.0
        if efficiency < 0.12 and have_delta <= 0:
            at = int(chunk[-1].get("at", 0))
            score = min(85, (1 - efficiency) * path_len * 0.4)
            add(
                at,
                "path_efficiency",
                f"walked ~{path_len:.0f} blocks, net ~{net:.0f}, little goal progress ({have_delta:+d} {goal_item})",
                score,
            )
            break


def _path_stats(chunk: list[dict], have_key: str) -> tuple[float, float, int]:
    path_len = 0.0
    first_block = chunk[0].get("block")
    last_block = chunk[-1].get("block")
    prev = None
    for point in chunk:
        block = point.get("block")
        if not block or not prev:
            prev = block
            continue
        path_len += math.dist((prev[0], prev[2]), (block[0], block[2]))
        prev = block
    net = 0.0
    if first_block and last_block:
        net = math.dist((first_block[0], first_block[2]), (last_block[0], last_block[2]))
    first_have = chunk[0].get(have_key, chunk[0].get("have"))
    last_have = chunk[-1].get(have_key, chunk[-1].get("have"))
    delta = 0
    if first_have is not None and last_have is not None:
        delta = int(last_have) - int(first_have)
    return path_len, net, delta


def _inventory_waste(timeline: list[dict], add) -> None:
    if len(timeline) < 2:
        return
    for item in _PLACEABLES:
        key = f"inv_{item}"
        seen = 0
        for index in range(1, len(timeline)):
            before = timeline[index - 1].get(key)
            after = timeline[index].get(key)
            if before is None or after is None:
                continue
            at = int(timeline[index].get("at", 0))
            if after > max(1, before) and after > seen + 1:
                add(
                    at,
                    "wasted_resource",
                    f"placed/extra {item} (now {after}, was {before})",
                    35 + after * 5,
                )
            seen = max(seen, int(after))
    drops = [point for point in timeline if point.get("waste_drop")]
    if drops:
        at = int(drops[0].get("at", 0))
        add(at, "wasted_resource", drops[0].get("waste_drop", "left dropped items"), 45)


def _event_inefficiency(events: list[dict], add) -> None:
    retry_counts: dict[str, int] = {}
    replan_at: list[int] = []
    detour_count = 0
    for event in events:
        at = int(event.get("at", 0))
        kind = event.get("kind", "")
        detail = event.get("detail", "")
        if kind == "retry":
            norm = _normalize_retry(detail)
            retry_counts[norm] = retry_counts.get(norm, 0) + 1
            if retry_counts[norm] >= 3:
                add(at, "repeat_action", f"repeated: {norm} ({retry_counts[norm]}x)", 40 + retry_counts[norm] * 8)
            if "replan" in detail.lower():
                replan_at.append(at)
                if len(replan_at) >= 2 and at - replan_at[-2] < 150:
                    add(at, "replan_loop", "replanning again within a few minutes", 55)
            if "left the dropped items" in detail.lower():
                add(at, "wasted_resource", detail, 50)
        if kind == "detour":
            detour_count += 1
            if detour_count >= 3 or len(detail) > 80:
                add(at, "long_detour", detail[:160], 30 + detour_count * 6)


def _slow_steps(events: list[dict], task_id: str, baselines_root: Path | None, add) -> None:
    if not baselines_root or not task_id:
        return
    for start, step, seconds in step_timings(events):
        is_slow, ratio, baseline = slow_step(baselines_root, task_id, step, float(seconds))
        if is_slow and baseline is not None:
            add(
                start + seconds // 2,
                "slow_step",
                f"{step} took {seconds}s (~{baseline:.0f}s usual, {ratio:.1f}x)",
                min(95, ratio * 15),
            )


def _normalize_retry(detail: str) -> str:
    text = detail.strip().lower()
    text = re.sub(r"\s+", " ", text)
    return text[:120]


def _still_at(timeline: list[dict]) -> int:
    block = None
    run_start = 0
    for point in timeline:
        at = int(point.get("at", 0))
        current = point.get("block")
        if current and current == block:
            continue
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