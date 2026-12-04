"""Reads a flight-recorder trace: one JSON line per pose or event, as the plugin's lab Recorder writes it.

A pose is written when it changed, and at least once a second, so a tick with
no pose line holds the pose before it. Every line has "t", the server tick;
event lines also have "ms" and their kind in "k". See docs/07-test-loop.md.
"""

from __future__ import annotations

import gzip
import json
import math
from bisect import bisect_right
from dataclasses import dataclass, field, replace
from pathlib import Path


@dataclass(frozen=True)
class Pose:
    t: int
    x: float
    y: float
    z: float
    yaw: float
    pitch: float
    vx: float
    vy: float
    vz: float
    flags: str
    forward: float | None = None
    strafe: float | None = None
    keys: str = ""

    @property
    def grounded(self) -> bool:
        return "g" in self.flags

    @property
    def wet(self) -> bool:
        return "w" in self.flags

    @property
    def bumped(self) -> bool:
        return "b" in self.flags

    @property
    def driven(self) -> bool:
        """Whether the helper's legs were being driven this tick, rather than it standing at rest."""
        return self.forward is not None

    @property
    def cell(self) -> tuple[int, int, int]:
        return math.floor(self.x), math.floor(self.y), math.floor(self.z)


@dataclass(frozen=True)
class Event:
    t: int
    kind: str
    data: dict

    def get(self, key: str, default: object = None) -> object:
        return self.data.get(key, default)


@dataclass
class Area:
    """Blocks around the helper at one moment: layers from low to high, x fastest then z."""
    t: int
    why: str
    origin: tuple[int, int, int]
    size: tuple[int, int, int]
    palette: list[str]
    layers: list[str]

    def block(self, x: int, y: int, z: int) -> str | None:
        ox, oy, oz = self.origin
        w, h, d = self.size
        dx, dy, dz = x - ox, y - oy, z - oz
        if not (0 <= dx < w and 0 <= dy < h and 0 <= dz < d):
            return None
        symbol = self.layers[dy][dz * w + dx]
        index = SYMBOLS.find(symbol)
        return self.palette[index] if 0 <= index < len(self.palette) else None


SYMBOLS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


@dataclass
class Trip:
    id: str
    world: str
    poses: list[Pose] = field(default_factory=list)
    events: list[Event] = field(default_factory=list)
    areas: list[Area] = field(default_factory=list)

    @property
    def start(self) -> int:
        return self.poses[0].t if self.poses else self.events[0].t if self.events else 0

    @property
    def end(self) -> int:
        last = [self.poses[-1].t] if self.poses else []
        last += [self.events[-1].t] if self.events else []
        return max(last, default=0)

    @property
    def seconds(self) -> float:
        return (self.end - self.start) / 20

    def of(self, *kinds: str) -> list[Event]:
        return [event for event in self.events if event.kind in kinds]

    def pose_at(self, tick: int) -> Pose | None:
        """The pose in force at a tick: the last one written at or before it."""
        index = bisect_right([pose.t for pose in self.poses], tick) - 1
        return self.poses[index] if index >= 0 else None

    def ticks(self, start: int | None = None, end: int | None = None) -> list[Pose]:
        """One pose for every tick in the range, carrying each forward until the next, stamped with its own tick."""
        if not self.poses:
            return []
        start = self.poses[0].t if start is None else max(start, self.poses[0].t)
        end = self.end if end is None else end
        out: list[Pose] = []
        index = max(0, bisect_right([pose.t for pose in self.poses], start) - 1)
        for tick in range(start, end + 1):
            while index + 1 < len(self.poses) and self.poses[index + 1].t <= tick:
                index += 1
            held = self.poses[index]
            out.append(held if held.t == tick else replace(held, t=tick))
        return out

    def area_near(self, tick: int, spot: tuple[int, int, int] | None = None) -> Area | None:
        """The block snapshot closest in time to a tick, among those that hold `spot` when any do."""
        holding = [area for area in self.areas if spot and area.block(*spot) is not None]
        return min(holding or self.areas, key=lambda area: abs(area.t - tick), default=None)

    def window(self, start: int, end: int) -> Trip:
        return Trip(
            self.id, self.world,
            [pose for pose in self.poses if start <= pose.t <= end],
            [event for event in self.events if start <= event.t <= end],
            [area for area in self.areas if start <= area.t <= end],
        )


def load(path: Path | str) -> Trip:
    path = Path(path)
    opener = gzip.open if path.suffix == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as handle:
        return parse(handle)


def parse(lines) -> Trip:
    trip = Trip("", "")
    for line in lines:
        line = line.strip()
        if not line:
            continue
        try:
            record = json.loads(line)
        except json.JSONDecodeError:
            # The last line of a trace still being written can be cut short.
            continue
        kind = record.get("k")
        tick = int(record.get("t", 0))
        if kind == "pose":
            trip.poses.append(pose(tick, record))
        elif kind == "area":
            trip.areas.append(Area(tick, record.get("why", ""), tuple(record["o"]), tuple(record["n"]),
                                   record["pal"], record["cells"]))
        else:
            if kind == "start":
                trip.id = record.get("id", "")
                trip.world = record.get("world", "")
            data = {key: value for key, value in record.items() if key not in ("t", "k")}
            trip.events.append(Event(tick, kind or "", data))
    return trip


def pose(tick: int, record: dict) -> Pose:
    x, y, z = record["p"]
    yaw, pitch = record["r"]
    vx, vy, vz = record["v"]
    held = record.get("in")
    return Pose(tick, x, y, z, yaw, pitch, vx, vy, vz, record.get("f", ""),
                held[0] if held else None, held[1] if held else None, held[2] if held else "")
