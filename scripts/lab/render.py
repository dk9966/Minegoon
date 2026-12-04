"""Draws a trace for people: a top-down map and a side view as SVG, and a short text story.

No game client runs. The ground under the path comes from the block
snapshots in the trace, so the map shows water, trees and stone where the
helper actually went.
"""

from __future__ import annotations

import html
import math
from collections import Counter
from pathlib import Path

from lab.trace import Area, Pose, Trip

GROUND = {
    "water": "#7fb3e6", "lava": "#f08a3c", "ice": "#cfe8f7",
    "leaves": "#8cc084", "log": "#8a6a43", "wood": "#b08d5b", "planks": "#c9a46b",
    "sand": "#eadca6", "gravel": "#b7b0a8", "stone": "#a7a7a7", "deepslate": "#6e6e74", "ore": "#9c8fb8",
    "grass": "#b7d79a", "dirt": "#b79b78", "snow": "#f4f6f8", "air": None,
}
PATH = "#2156b8"
WET = "#11a5c9"
BUMP = "#d62728"
ROUTE = "#888888"
SCALE = 6
PAD = 24


def colour(block: str | None) -> str | None:
    if not block:
        return None
    for word, fill in GROUND.items():
        if word in block:
            return fill
    return "#c8c8c8"


def ground_tiles(trip: Trip) -> dict[tuple[int, int], str]:
    """For each column seen, the colour of the highest solid block under the feet in the latest snapshot."""
    tiles: dict[tuple[int, int], str] = {}
    for area in trip.areas:
        for (x, z), block in surface(area).items():
            fill = colour(block)
            if fill:
                tiles[(x, z)] = fill
    return tiles


def surface(area: Area) -> dict[tuple[int, int], str]:
    ox, oy, oz = area.origin
    w, h, d = area.size
    top: dict[tuple[int, int], str] = {}
    # The snapshot is centred on the feet, so the layers below the middle are the ground.
    for dy in range(h // 2 - 1, -1, -1):
        for dz in range(d):
            for dx in range(w):
                key = (ox + dx, oz + dz)
                if key in top:
                    continue
                block = area.block(ox + dx, oy + dy, oz + dz)
                if block and block not in ("air", "cave_air", "short_grass", "tall_grass", "fern"):
                    top[key] = block
    return top


def top_down(trip: Trip, focus: tuple[int, int] | None = None, title: str = "") -> str:
    poses = trip.poses
    tiles = ground_tiles(trip)
    routes = [event.get("cells") or [] for event in trip.of("route")]
    xs = [pose.x for pose in poses] + [x for x, _ in tiles] + [cells[i] for cells in routes for i in range(0, len(cells), 3)]
    zs = [pose.z for pose in poses] + [z for _, z in tiles] + [cells[i + 2] for cells in routes for i in range(0, len(cells), 3)]
    if focus:
        xs.append(focus[0])
        zs.append(focus[1])
    if not xs:
        return svg(200, 60, ['<text x="10" y="30">empty trace</text>'])
    min_x, max_x, min_z, max_z = min(xs) - 2, max(xs) + 2, min(zs) - 2, max(zs) + 2
    width = (max_x - min_x) * SCALE + 2 * PAD
    height = (max_z - min_z) * SCALE + 2 * PAD + 20

    def at(x: float, z: float) -> tuple[float, float]:
        return round(PAD + (x - min_x) * SCALE, 1), round(PAD + 20 + (z - min_z) * SCALE, 1)

    parts = [f'<text x="{PAD}" y="16" font-size="13">{html.escape(title or trip.id)} '
             f'({trip.seconds:.0f}s, north up)</text>']
    for (x, z), fill in tiles.items():
        px, pz = at(x, z)
        parts.append(f'<rect x="{px}" y="{pz}" width="{SCALE}" height="{SCALE}" fill="{fill}" opacity="0.55"/>')
    for cells in routes:
        points = " ".join(f"{px},{pz}" for px, pz in (at(cells[i] + 0.5, cells[i + 2] + 0.5)
                                                       for i in range(0, len(cells), 3)))
        if points:
            parts.append(f'<polyline points="{points}" fill="none" stroke="{ROUTE}" stroke-width="1" '
                         f'stroke-dasharray="3 3"/>')
    for run, wet in runs(poses):
        points = " ".join(f"{px},{pz}" for px, pz in (at(pose.x, pose.z) for pose in run))
        parts.append(f'<polyline points="{points}" fill="none" stroke="{WET if wet else PATH}" stroke-width="2"/>')
    for pose in poses:
        if pose.bumped and pose.driven:
            px, pz = at(pose.x, pose.z)
            parts.append(f'<circle cx="{px}" cy="{pz}" r="2" fill="{BUMP}"/>')
    parts += markers(trip, at)
    if poses:
        parts.append(dot(*at(poses[0].x, poses[0].z), "#2ca02c", "start"))
        parts.append(dot(*at(poses[-1].x, poses[-1].z), "#000000", "end"))
    if focus:
        parts.append(dot(*at(*focus), "#9467bd", "goal"))
    parts.append(legend(PAD, height - 4))
    return svg(width, height + 14, parts)


def side_view(trip: Trip, title: str = "") -> str:
    """Height against distance walked, so climbs, drops and swims show as shapes."""
    poses = trip.poses
    if len(poses) < 2:
        return svg(200, 60, ['<text x="10" y="30">too short to draw</text>'])
    walked = [0.0]
    for before, after in zip(poses, poses[1:]):
        walked.append(walked[-1] + math.hypot(after.x - before.x, after.z - before.z))
    low = min(pose.y for pose in poses) - 2
    high = max(pose.y for pose in poses) + 2
    scale_x = min(SCALE, 900 / max(walked[-1], 1))
    scale_y = SCALE
    width = walked[-1] * scale_x + 2 * PAD
    height = (high - low) * scale_y + 2 * PAD + 20

    def at(distance: float, y: float) -> tuple[float, float]:
        return round(PAD + distance * scale_x, 1), round(PAD + 20 + (high - y) * scale_y, 1)

    parts = [f'<text x="{PAD}" y="16" font-size="13">{html.escape(title or trip.id)}: height over '
             f'{walked[-1]:.0f} blocks walked, y {low + 2:.0f} to {high - 2:.0f}</text>']
    index = 0
    for run, wet in runs(poses):
        points = []
        for pose in run:
            while index < len(poses) and poses[index] is not pose:
                index += 1
            points.append("{},{}".format(*at(walked[min(index, len(walked) - 1)], pose.y)))
        parts.append(f'<polyline points="{" ".join(points)}" fill="none" stroke="{WET if wet else PATH}" '
                     f'stroke-width="2"/>')
    return svg(width, height, parts)


def runs(poses: list[Pose]) -> list[tuple[list[Pose], bool]]:
    """The path split where it goes into or out of water, each piece overlapping the next by one pose."""
    pieces: list[tuple[list[Pose], bool]] = []
    for pose in poses:
        if pieces and pieces[-1][1] == pose.wet:
            pieces[-1][0].append(pose)
        else:
            if pieces:
                pieces[-1][0].append(pose)
            pieces.append(([pose], pose.wet))
    return pieces


def markers(trip: Trip, at) -> list[str]:
    parts = []
    for event in trip.events:
        spot = event.get("at")
        if not isinstance(spot, list) or len(spot) < 3:
            continue
        px, pz = at(spot[0] + 0.5, spot[2] + 0.5)
        tip = html.escape(f"{event.t}: {event.kind} {describe(event)}")
        if event.kind == "break":
            parts.append(f'<g><title>{tip}</title><path d="M{px - 3},{pz - 3}L{px + 3},{pz + 3}M{px - 3},{pz + 3}'
                         f'L{px + 3},{pz - 3}" stroke="#7a4a1d" stroke-width="1.5"/></g>')
        elif event.kind == "place":
            parts.append(f'<g><title>{tip}</title><path d="M{px - 3},{pz}L{px + 3},{pz}M{px},{pz - 3}L{px},{pz + 3}" '
                         f'stroke="#2e7d32" stroke-width="1.5"/></g>')
        elif event.kind in ("trouble", "death"):
            parts.append(f'<g><title>{tip}</title><circle cx="{px}" cy="{pz}" r="5" fill="none" stroke="{BUMP}" '
                         f'stroke-width="2"/></g>')
        elif event.kind == "guarded":
            parts.append(f'<g><title>{tip}</title><rect x="{px - 4}" y="{pz - 4}" width="8" height="8" fill="none" '
                         f'stroke="#e377c2" stroke-width="2"/></g>')
    return parts


def describe(event) -> str:
    return " ".join(f"{key}={value}" for key, value in event.data.items() if key not in ("ms", "cells"))


def dot(x: float, z: float, fill: str, label: str) -> str:
    return (f'<circle cx="{x}" cy="{z}" r="4" fill="{fill}"/>'
            f'<text x="{x + 6}" y="{z - 6}" font-size="11">{label}</text>')


def legend(x: float, y: float) -> str:
    items = [(PATH, "walked"), (WET, "in water"), (ROUTE, "planned"), (BUMP, "wall bump"),
             ("#7a4a1d", "broke"), ("#2e7d32", "placed")]
    parts = []
    for index, (fill, label) in enumerate(items):
        lx = x + index * 90
        parts.append(f'<rect x="{lx}" y="{y - 8}" width="10" height="10" fill="{fill}"/>'
                     f'<text x="{lx + 14}" y="{y + 1}" font-size="11">{label}</text>')
    return "".join(parts)


def svg(width: float, height: float, parts: list[str]) -> str:
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{width:.0f}" height="{height:.0f}" '
            f'font-family="sans-serif"><rect width="100%" height="100%" fill="#ffffff"/>'
            + "".join(parts) + "</svg>\n")


def story(trip: Trip, since: int | None = None) -> list[str]:
    """What happened, in order, one line per thing that matters, timed from `since` or the trip's start.
    Steps, poses and creature counts are summed up."""
    lines = [f"trace {trip.id} in {trip.world}: {trip.seconds:.0f}s, {len(trip.poses)} poses, "
             f"{len(trip.events)} events"]
    start = trip.start if since is None else since
    broke: Counter[str] = Counter()
    steps = 0
    for event in trip.events:
        when = f"{(event.t - start) / 20:6.1f}s"
        if event.kind == "break":
            broke[str(event.get("b"))] += 1
            continue
        if event.kind == "step":
            steps += 1
            continue
        if event.kind in ("near", "vitals", "inv", "pose"):
            continue
        if event.kind == "route":
            detail = (f"from {event.get('from')} {'complete' if event.get('complete') else 'partial'}, "
                      f"cost {event.get('cost')}, {len(event.get('cells') or []) // 3} cells, "
                      f"{event.get('millis')} ms" if event.get("found") else f"from {event.get('from')}: none found")
        else:
            detail = describe(event)
        lines.append(f"{when} {event.kind}: {detail}"[:200])
    if steps:
        lines.append(f"route steps passed: {steps}")
    if broke:
        lines.append("broke: " + ", ".join(f"{count} {block}" for block, count in broke.most_common()))
    held = trip.of("inv")
    if held:
        lines.append("holding at the end: " + (", ".join(f"{n} {item}" for item, n in held[-1].get("items", {}).items())
                                              or "nothing"))
    return lines


def write(trip: Trip, out: Path, focus: tuple[int, int] | None = None) -> list[Path]:
    out.mkdir(parents=True, exist_ok=True)
    files = [out / f"{trip.id}-map.svg", out / f"{trip.id}-side.svg", out / f"{trip.id}-story.txt"]
    files[0].write_text(top_down(trip, focus))
    files[1].write_text(side_view(trip))
    files[2].write_text("\n".join(story(trip)) + "\n")
    return files
