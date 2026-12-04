"""Pages: one flagged moment written out for a reader that cannot watch the game.

A page holds what the task was, why the moment was flagged, the body every half
second, the events, and the blocks around the helper as lettered slices, one
per height, with a key. This is the text a model judge reads in place of video,
and a person can read it too; a map of the window is drawn beside it.
"""

from __future__ import annotations

from pathlib import Path

from lab import render
from lab.critic import Moment, TICKS
from lab.trace import Area, Trip

REACH = 7
LAYERS = (-1, 0, 1, 2)
EMPTY = {"air", "cave_air", "void_air"}
LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


def page(trip: Trip, record: dict, moment: Moment, number: int, of: int) -> str:
    start = trip.start
    lines = [
        f"Moment {number} of {of} in trip {record['id']}",
        f"Task: {describe_ask(record)}",
        f"Flagged as {moment.kind}: {moment.detail}",
        f"Window: {seconds(moment.start, start)} to {seconds(moment.end, start)} into the trip",
        "",
        "Body every half second: time, x y z, facing, flags, then what the legs were told. "
        "Flags: g on ground, w in water, u head under water, l in lava, c climbing, b pressed against a wall. "
        "Legs: forward and sideways from -1 to 1, then j jump, s sprint, n sneak; 'rest' when not driven.",
    ]
    for pose in trip.ticks(moment.start, moment.end)[::TICKS // 2]:
        legs = f"fwd {pose.forward:+.1f} side {pose.strafe:+.1f} {pose.keys}" if pose.driven else "rest"
        lines.append(f"  {seconds(pose.t, start)}  {pose.x:8.2f} {pose.y:6.2f} {pose.z:8.2f}  "
                     f"yaw {pose.yaw:5.0f}  {pose.flags or '-':6} {legs}")
    lines += ["", "What happened in the window:"]
    window = trip.window(moment.start, moment.end)
    lines += [f"  {line}" for line in render.story(window, start)[1:]] or ["  nothing recorded"]
    middle = trip.pose_at(moment.center)
    area = trip.area_near(moment.center, middle.cell) if middle else None
    if middle and area:
        lines += ["", *slices(area, middle.cell, start)]
    return "\n".join(lines) + "\n"


def slices(area: Area, at: tuple[int, int, int], start: int) -> list[str]:
    """Blocks around a spot, a square slice per height from one below the feet to above the head.
    North is up, east is right. The helper's column is marked with @ at feet and head height."""
    x, y, z = at
    key: dict[str, str] = {}
    out = [f"Blocks around the helper (at {x} {y} {z}), {2 * REACH + 1} by {2 * REACH + 1}, north up, "
           f"as saved {seconds(area.t, start).strip()} into the trip. '.' is air, '?' is outside what was saved."]
    for dy in LAYERS:
        out.append(f"  height {y + dy} ({name_of(dy)}):")
        for dz in range(-REACH, REACH + 1):
            row = []
            for dx in range(-REACH, REACH + 1):
                if dx == 0 and dz == 0 and dy in (0, 1):
                    row.append("@")
                    continue
                block = area.block(x + dx, y + dy, z + dz)
                row.append(letter(block, key))
            out.append("    " + " ".join(row))
    out.append("  key: " + ", ".join(f"{symbol} {block}" for block, symbol in key.items()))
    return out


def letter(block: str | None, key: dict[str, str]) -> str:
    if block is None:
        return "?"
    if block in EMPTY:
        return "."
    if block not in key:
        key[block] = LETTERS[len(key)] if len(key) < len(LETTERS) else "*"
    return key[block]


def name_of(dy: int) -> str:
    return {-1: "the ground under the feet", 0: "feet", 1: "head", 2: "above the head"}[dy]


def seconds(tick: int, start: int) -> str:
    return f"{(tick - start) / TICKS:6.1f}s"


def describe_ask(record: dict) -> str:
    probe = record.get("probe") or {}
    done = ("it passes when the helper says it cannot be done" if probe.get("impossible")
            else "it passes on winning the fight" if probe.get("won")
            else "it passes holding " + ", ".join(f"{count} {item}" for item, count in (probe.get("holds") or {}).items()))
    return f"{record.get('ask')}; {done}"


def write(trip: Trip, record: dict, moments: list[Moment], out: Path) -> list[Path]:
    """A text page and a map for each moment, named by trip and number."""
    out.mkdir(parents=True, exist_ok=True)
    files = []
    for number, moment in enumerate(moments, 1):
        text = out / f"{record['id']}-m{number}.txt"
        text.write_text(page(trip, record, moment, number, len(moments)))
        middle = trip.pose_at(moment.center)
        focus = (middle.x, middle.z) if middle else None
        drawing = out / f"{record['id']}-m{number}.svg"
        drawing.write_text(render.top_down(trip.window(moment.start, moment.end), focus,
                                           f"{record['id']} moment {number}: {moment.kind}"))
        files += [text, drawing]
    return files
