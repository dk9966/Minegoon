"""Small traces written the way the plugin's Recorder writes them, for tests."""

from __future__ import annotations

import json


class Writer:
    def __init__(self, trip: str = "t1", world: str = "run_a", tick: int = 100) -> None:
        self.tick = tick
        self.lines: list[str] = []
        self.event("start", id=trip, world=world)

    def event(self, kind: str, **data: object) -> Writer:
        self.lines.append(json.dumps({"t": self.tick, "ms": self.tick * 50, "k": kind, **data}))
        return self

    def pose(self, x: float, y: float, z: float, flags: str = "g", driven: bool = True, keys: str = "",
             yaw: float = 0.0, vy: float = 0.0) -> Writer:
        line = {"t": self.tick, "k": "pose", "p": [x, y, z], "r": [yaw, 0.0], "v": [0.0, vy, 0.0], "f": flags}
        if driven:
            line["in"] = [1.0, 0.0, keys]
        self.lines.append(json.dumps(line))
        return self

    def wait(self, ticks: int) -> Writer:
        self.tick += ticks
        return self

    def walk(self, start: tuple[float, float, float], end: tuple[float, float, float], ticks: int,
             flags: str = "g", keys: str = "") -> Writer:
        """Poses every tick along a straight line."""
        for step in range(ticks + 1):
            share = step / ticks
            self.pose(*(round(a + (b - a) * share, 3) for a, b in zip(start, end)), flags=flags, keys=keys)
            self.tick += 1
        self.tick -= 1
        return self

    def area(self, origin: tuple[int, int, int], ground: str = "grass_block", why: str = "every") -> Writer:
        """A 15 by 5 by 15 snapshot: two layers of ground, then air."""
        layers = ["0" * 225, "0" * 225, "1" * 225, "1" * 225, "1" * 225]
        return self.event("area", why=why, o=list(origin), n=[15, 5, 15], pal=[ground, "air"], cells=layers)

    def text(self) -> str:
        return "\n".join(self.lines) + "\n"
