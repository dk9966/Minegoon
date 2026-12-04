"""Grades one trip from its record and trace: gates for the result, metrics for the process, and flagged moments.

Gates are pass or fail and come from the harness's own reading of the world:
the probe, the time limit, no death, the player's base and chests untouched.
A lagging server fails the setup, not the helper. Metrics say how the trip
went; each has a limit in lab/limits.yaml, set from good runs. A limit fails a
trip only once it has been set from good runs; a hand-set one only flags. A flagged moment
is a stretch of the trace worth a closer look: stuck, looping, bumping, a
fall, a long idle, a death, a trouble, a failure repeated.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from fnmatch import fnmatch
from pathlib import Path

import yaml

from lab.scenes import DATA
from lab.trace import Pose, Trip

TICKS = 20
LIMITS = DATA / "limits.yaml"
SETUP_TPS = 18.0
STUCK_TICKS = 60
STUCK_BLOCKS = 1.0
TURN_SPIKE = 60.0
FALL_BLOCKS = 4.0
IDLE_TICKS = 10 * TICKS
BUSY = {"break", "place", "pickup", "eat", "model", "step", "route", "say"}
PAD = 6 * TICKS
LONGEST = 30 * TICKS
MOST = 6
SEVERITY = ("death", "trouble", "failed", "stuck", "fall", "idle", "water", "loop", "bump")


@dataclass
class Moment:
    kind: str
    start: int
    end: int
    detail: str = ""

    @property
    def center(self) -> int:
        return (self.start + self.end) // 2


@dataclass
class Verdict:
    id: str
    gates: dict[str, bool]
    setup_ok: bool
    passed: bool
    metrics: dict[str, float | None]
    over: dict[str, str]
    failing: dict[str, str]
    moments: list[Moment] = field(default_factory=list)

    def as_dict(self) -> dict:
        return {"id": self.id, "gates": self.gates, "setup_ok": self.setup_ok, "passed": self.passed,
                "metrics": self.metrics, "over": self.over, "failing": self.failing,
                "moments": [moment.__dict__ | {"center": moment.center} for moment in self.moments]}


def judge_trip(record: dict, trip: Trip | None, limits: dict | None = None) -> Verdict:
    limits = load_limits() if limits is None else limits
    gates = result_gates(record, trip)
    tps = record.get("tps") or []
    setup_ok = record.get("status") not in ("harness", "skipped", "crash") and (not tps or min(tps) >= SETUP_TPS)
    measured = metrics(trip, record) if trip else {}
    over = over_limits(measured, limits)
    failing = {name: note for name, note in over.items() if "from" in limits[name]}
    moments = flag(trip, over) if trip else []
    return Verdict(record["id"], gates, setup_ok, setup_ok and all(gates.values()), measured, over, failing, moments)


# Gates


def result_gates(record: dict, trip: Trip | None) -> dict[str, bool]:
    gates = {
        "probe": bool(record.get("probe_met")),
        "in_time": record.get("outcome") == "finished",
        "alive": not (trip and trip.of("death")),
    }
    box = record.get("base_box")
    if box:
        gates["base_intact"] = not any(inside(box, event.get("at")) for event in trip.of("break")) if trip else True
    before, after = record.get("chests_before") or {}, record.get("chests_after") or {}
    if before:
        gates["chests_untouched"] = all(
            (after.get(spot) or {}).get(item, 0) >= count for spot, items in before.items()
            for item, count in items.items())
    return gates


def inside(box: list[int], at: object) -> bool:
    if not isinstance(at, list) or len(at) < 3:
        return False
    x1, y1, z1, x2, y2, z2 = box
    return x1 <= at[0] <= x2 and y1 <= at[1] <= y2 and z1 <= at[2] <= z2


# Metrics


def trying(pose: Pose) -> bool:
    """Pressing to move: forward, sideways or jump, as against standing still or mining in place."""
    return pose.driven and (abs(pose.forward or 0) > 0.01 or abs(pose.strafe or 0) > 0.01 or "j" in pose.keys)


def metrics(trip: Trip, record: dict) -> dict[str, float | None]:
    ticks = trip.ticks()
    if not ticks:
        return {}
    # Rates count at least a minute, so a few events in a short trip stay a few.
    minutes = max(len(ticks) / TICKS / 60, 1)
    moving = [pose for pose in ticks if trying(pose)]
    moving_minutes = max(len(moving) / TICKS / 60, 1)
    walked = walked_blocks(ticks)
    flat_walked = sum(math.hypot(b.x - a.x, b.z - a.z) for a, b in zip(ticks, ticks[1:]))
    return {
        "seconds": round(len(ticks) / TICKS, 1),
        "walked_blocks": round(walked, 1),
        **efficiency(trip, record, ticks),
        "stuck_seconds": round(len(stuck_ticks(ticks)) / TICKS, 1),
        "loops_per_minute": round(back_and_forth(ticks) / moving_minutes, 2),
        "bumps_per_minute": round(rising(ticks, bumping) / moving_minutes, 2),
        "jumps_per_block": round(rising(ticks, jumping) / max(flat_walked, 1), 3),
        "turn_spikes_per_minute": round(turn_spikes(ticks) / moving_minutes, 2),
        "replans_per_minute": round(len(trip.of("route")) / minutes, 2),
        "setbacks": len(trip.of("setback")),
        "repeated_failures": repeated_failures(trip),
        "idle_seconds": round(sum(end - start for start, end in idle_stretches(trip, ticks)) / TICKS, 1),
        "water_seconds": round(sum(1 for pose in ticks if pose.wet) / TICKS, 1),
        "falls": len(falls(ticks)),
        "damage": round(sum(float(event.get("dmg") or 0) for event in trip.of("hurt")), 1),
        "deaths": len(trip.of("death")),
        "model_calls_per_minute": round(len(trip.of("model")) / minutes, 2),
        "model_cost": round(sum(float(event.get("cost") or 0) for event in trip.of("model")), 4),
    }


def walked_blocks(ticks: list[Pose]) -> float:
    return sum(math.dist((a.x, a.y, a.z), (b.x, b.y, b.z)) for a, b in zip(ticks, ticks[1:]))


def efficiency(trip: Trip, record: dict, ticks: list[Pose]) -> dict[str, float | None]:
    """The best route from the door to the nearest target, as measured on the fresh world before the trip,
    against what this trip walked and took until it first picked a target up. Like SPL in navigation
    benchmarks: 1 is the best route, 0 is never getting one."""
    wanted = list((record.get("probe") or {}).get("holds") or {})
    best_blocks, best_ticks = record.get("best_blocks"), record.get("best_ticks")
    if not wanted or not best_blocks:
        return {"path_efficiency": None, "time_efficiency": None}
    first = next((event for event in trip.of("pickup")
                  if any(fnmatch(str(event.get("item")), pattern) for pattern in wanted)), None)
    if first is None:
        return {"path_efficiency": 0.0, "time_efficiency": 0.0}
    walked = walked_blocks([pose for pose in ticks if pose.t <= first.t])
    took = first.t - trip.start
    return {"path_efficiency": round(min(1.0, best_blocks / max(walked, 1)), 3),
            "time_efficiency": round(min(1.0, (best_ticks or 0) / max(took, 1)), 3)}


def stuck_ticks(ticks: list[Pose]) -> set[int]:
    """Ticks that end a span of STUCK_TICKS pressing to move all along while getting less than a block anywhere."""
    stuck: set[int] = set()
    run = 0
    for index, pose in enumerate(ticks):
        run = run + 1 if trying(pose) else 0
        if run > STUCK_TICKS:
            before = ticks[index - STUCK_TICKS]
            if math.dist((pose.x, pose.y, pose.z), (before.x, before.y, before.z)) < STUCK_BLOCKS:
                stuck.update(earlier.t for earlier in ticks[index - STUCK_TICKS:index + 1])
    return stuck


def jumping(pose: Pose) -> bool:
    """Jump held on land or in the air. In water, jump is how the body swims up, so it is not counted."""
    return "j" in pose.keys and not pose.wet


def bumping(pose: Pose) -> bool:
    """Pressed into a wall while walking. Pressing into vines or a ladder is how climbing works, so it is left out."""
    return pose.bumped and trying(pose) and "c" not in pose.flags


def cells(ticks: list[Pose]) -> list[tuple[int, int, int]]:
    """The column the body was in, each change once, with the tick it entered."""
    seen: list[tuple[int, int, int]] = []
    for pose in ticks:
        cell = (math.floor(pose.x), math.floor(pose.z))
        if not seen or seen[-1][:2] != cell:
            seen.append((*cell, pose.t))
    return seen


def back_and_forth(ticks: list[Pose]) -> int:
    """Times the body went A, B, A: into a column and straight back out the way it came."""
    path = cells(ticks)
    return sum(1 for a, _, c in zip(path, path[1:], path[2:]) if a[:2] == c[:2])


def rising(ticks: list[Pose], test) -> int:
    count = 0
    was = False
    for pose in ticks:
        now = bool(test(pose))
        if now and not was:
            count += 1
        was = now
    return count


def turn(a: float, b: float) -> float:
    return abs((b - a + 180) % 360 - 180)


def turn_spikes(ticks: list[Pose]) -> int:
    return sum(1 for a, b in zip(ticks, ticks[1:]) if trying(b) and turn(a.yaw, b.yaw) > TURN_SPIKE)


def repeated_failures(trip: Trip) -> int:
    """Failed moves and given-up walks that had already failed the same way, in the same spot, on this trip."""
    seen: set[tuple] = set()
    repeats = 0
    for event in trip.events:
        if event.kind == "route_failed":
            key = ("route", event.get("why"), event.get("detail"))
        elif event.kind == "trouble":
            about = event.get("about") or {}
            key = ("trouble", event.get("why"), str(about.get("focus") or about.get("on") or about.get("task")))
        else:
            continue
        repeats += key in seen
        seen.add(key)
    return repeats


def idle_stretches(trip: Trip, ticks: list[Pose]) -> list[tuple[int, int]]:
    """Spans of IDLE_TICKS or more with no move pressed and nothing done, while the trip was on."""
    busy = sorted(event.t for event in trip.events if event.kind in BUSY)
    stretches = []
    start = None
    for pose in ticks + [None]:
        quiet = pose is not None and not trying(pose)
        if quiet and start is None:
            start = pose.t
        elif not quiet and start is not None:
            end = (pose.t if pose else ticks[-1].t)
            if end - start >= IDLE_TICKS and not any(start <= tick <= end for tick in busy):
                stretches.append((start, end))
            start = None
    return stretches


def falls(ticks: list[Pose]) -> list[tuple[int, float]]:
    """Landings at least FALL_BLOCKS below the last ground, outside water: (tick, blocks dropped)."""
    out = []
    ground = None
    airborne = False
    for pose in ticks:
        if pose.grounded or pose.wet or "c" in pose.flags:
            if airborne and ground is not None and not pose.wet and ground - pose.y >= FALL_BLOCKS:
                out.append((pose.t, round(ground - pose.y, 1)))
            ground = pose.y
            airborne = False
        else:
            airborne = True
    return out


def over_limits(measured: dict, limits: dict) -> dict[str, str]:
    over = {}
    for name, rule in limits.items():
        value = measured.get(name)
        if value is None or not isinstance(rule, dict):
            continue
        if "max" in rule and value > rule["max"]:
            over[name] = f"{value} over {rule['max']}"
        if "min" in rule and value < rule["min"]:
            over[name] = f"{value} under {rule['min']}"
    return over


# Moments


def flag(trip: Trip, over: dict[str, str] | None = None) -> list[Moment]:
    ticks = trip.ticks()
    found: list[Moment] = []
    found += spans("stuck", sorted(stuck_ticks(ticks)), 5 * TICKS, "pressing to move and getting nowhere")
    path = cells(ticks)
    turns = [c[2] for a, _, c in zip(path, path[1:], path[2:]) if a[:2] == c[:2]]
    found += clusters("loop", turns, 4, 10 * TICKS, "back and forth over the same column")
    bumps = [pose.t for before, pose in zip(ticks, ticks[1:]) if bumping(pose) and not bumping(before)]
    found += clusters("bump", bumps, 6, 10 * TICKS, "walking into a wall again and again")
    for tick, drop in falls(ticks):
        found.append(Moment("fall", tick - 2 * TICKS, tick, f"fell {drop} blocks"))
    for start, end in idle_stretches(trip, ticks):
        if end - start >= 20 * TICKS:
            found.append(Moment("idle", start, end, f"did nothing for {(end - start) // TICKS}s"))
    wet = [pose.t for pose in ticks if pose.wet]
    found += spans("water", wet, 15 * TICKS, "in water a long time")
    for event in trip.of("death"):
        found.append(Moment("death", event.t - 10 * TICKS, event.t, f"died: {event.get('cause')}"))
    for event in trip.of("trouble"):
        found.append(Moment("trouble", event.t - 10 * TICKS, event.t, str(event.get("why"))))
    for event in trip.of("route_failed"):
        found.append(Moment("failed", event.t - 5 * TICKS, event.t, f"no way: {event.get('why')} {event.get('detail')}"))
    for name, note in (over or {}).items():
        marks = rate_marks(name, trip, ticks)
        if marks:
            start = densest(marks, 20 * TICKS)
            found.append(Moment(name, start, start + 20 * TICKS, f"{name.replace('_', ' ')} {note}, worst here"))
    return worst(merge(found, trip))


def worst(moments: list[Moment], most: int = MOST) -> list[Moment]:
    """The `most` most serious moments, by their most serious kind, then longest; back in time order."""
    def rank(moment: Moment) -> tuple[int, int]:
        kinds = moment.kind.split("+")
        return (min(SEVERITY.index(kind) if kind in SEVERITY else len(SEVERITY) for kind in kinds),
                moment.start - moment.end)
    return sorted(sorted(moments, key=rank)[:most], key=lambda moment: moment.start)


def rate_marks(name: str, trip: Trip, ticks: list[Pose]) -> list[int]:
    """The ticks a per-minute or per-block metric counts, so its worst stretch can be found."""
    if name == "jumps_per_block":
        return [b.t for a, b in zip(ticks, ticks[1:]) if jumping(b) and not jumping(a)]
    if name == "turn_spikes_per_minute":
        return [b.t for a, b in zip(ticks, ticks[1:]) if trying(b) and turn(a.yaw, b.yaw) > TURN_SPIKE]
    if name == "replans_per_minute":
        return [event.t for event in trip.of("route")]
    if name == "model_calls_per_minute":
        return [event.t for event in trip.of("model")]
    return []


def densest(marks: list[int], width: int) -> int:
    """The start of the `width`-tick window holding the most marks."""
    best, start = 0, marks[0]
    low = 0
    for high, tick in enumerate(marks):
        while tick - marks[low] > width:
            low += 1
        if high - low + 1 > best:
            best, start = high - low + 1, marks[low]
    return start


def spans(kind: str, marked: list[int], shortest: int, detail: str) -> list[Moment]:
    """Runs of consecutive marked ticks at least `shortest` long."""
    out = []
    start = previous = None
    for tick in marked + [None]:
        if tick is not None and previous is not None and tick == previous + 1:
            previous = tick
            continue
        if start is not None and previous - start + 1 >= shortest:
            out.append(Moment(kind, start, previous, f"{detail}, {(previous - start + 1) // TICKS}s"))
        start = previous = tick
    return out


def clusters(kind: str, ticks: list[int], least: int, within: int, detail: str) -> list[Moment]:
    """Places where at least `least` of the ticks fall inside one `within` window."""
    out = []
    index = 0
    while index + least <= len(ticks):
        if ticks[index + least - 1] - ticks[index] <= within:
            end = index + least - 1
            while end + 1 < len(ticks) and ticks[end + 1] - ticks[end] <= within // least * 2:
                end += 1
            out.append(Moment(kind, ticks[index], ticks[end], f"{detail}, {end - index + 1} times"))
            index = end + 1
        else:
            index += 1
    return out


def merge(found: list[Moment], trip: Trip) -> list[Moment]:
    """Moments padded with the lead-up to them, then overlapping ones joined and named by their kinds, as long
    as the joined one stays within LONGEST ticks. A single moment longer than that keeps its last LONGEST."""
    padded = sorted((Moment(moment.kind, max(trip.start, moment.start - PAD), min(trip.end, moment.end + PAD // 2),
                            moment.detail) for moment in found), key=lambda moment: moment.start)
    merged: list[Moment] = []
    for moment in padded:
        last = merged[-1] if merged else None
        if last and moment.start <= last.end and max(last.end, moment.end) - last.start <= LONGEST:
            kinds = last.kind.split("+")
            if moment.kind not in kinds:
                last.kind = "+".join(kinds + [moment.kind])
                last.detail = f"{last.detail}; {moment.detail}"
            last.end = max(last.end, moment.end)
        else:
            merged.append(moment)
    for moment in merged:
        moment.start = max(moment.start, moment.end - LONGEST)
    return merged


# Limits


def load_limits(path: Path = LIMITS) -> dict:
    if not path.exists():
        return {}
    return (yaml.safe_load(path.read_text()) or {}).get("limits", {})


def calibrate(good: list[dict[str, float | None]], current: dict, margin: float = 1.25, least: int = 5) -> dict:
    """New limits from the metrics of good runs: the 90th percentile times the margin for a maximum, the 10th
    divided by it for a minimum. A metric with fewer than `least` good values keeps its current limit."""
    out = {}
    for name, rule in current.items():
        values = sorted(value for value in (run.get(name) for run in good) if value is not None)
        if len(values) < least:
            out[name] = dict(rule)
            continue
        if "max" in rule:
            out[name] = {"max": round(max(rule.get("floor", 0), percentile(values, 0.9) * margin), 3)}
        else:
            out[name] = {"min": round(percentile(values, 0.1) / margin, 3)}
        if "floor" in rule:
            out[name]["floor"] = rule["floor"]
        out[name]["from"] = len(values)
    return out


def percentile(values: list[float], share: float) -> float:
    position = (len(values) - 1) * share
    low = math.floor(position)
    high = min(low + 1, len(values) - 1)
    return values[low] + (values[high] - values[low]) * (position - low)
