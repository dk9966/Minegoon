from __future__ import annotations

import json
import time
from pathlib import Path
from typing import Any

from .setup import normalize_trip_setup, read_setup_result, write_trip_setup


def _place_on_ground(lt, lane, x: int, z: int) -> tuple[bool, str, dict[str, float]]:
    """Resolve a stand on solid ground, shifting to a neighbour column when needed."""
    try:
        nx, nz, y = lt.ground_stand(lane, x, 64, z)
        return True, "", {"x": nx + 0.5, "y": float(y), "z": nz + 0.5}
    except RuntimeError as error:
        return False, str(error), {}


def sync_trip_setup_position(lane, lt) -> None:
    """After carve moves the helper, keep trip-setup anchor Y in sync for harness verify."""
    spec_path = lt.state_dir(lane.data, lane.name) / "trip-setup.json"
    if not spec_path.exists():
        return
    import json

    x, y, z = lt.position(lane.helper)
    spec = json.loads(spec_path.read_text())
    pos = dict(spec.get("position") or {})
    pos.update({"x": x + 0.5, "y": float(y), "z": z + 0.5})
    spec["position"] = pos
    write_trip_setup(spec_path, spec)


def apply_trip_setup(lane, isolate: dict[str, Any], spot: tuple[int, int], lt) -> tuple[bool, str]:
    """Reset lane, place helper, apply plan setup via plugin; verify before the trip clock."""
    try:
        return _apply_trip_setup(lane, isolate, spot, lt)
    except RuntimeError as error:
        return False, str(error)


def _apply_trip_setup(lane, isolate: dict[str, Any], spot: tuple[int, int], lt) -> tuple[bool, str]:
    lt.prepare_lane(lane)
    dimension = str(isolate.get("dimension") or lane.name)
    spec = normalize_trip_setup(isolate, dimension=dimension)
    position = spec.get("position")
    route_dimension = str(spec.pop("route_dimension", "overworld") or "overworld").lower()
    other_world = {"nether": "world_nether", "the_nether": "world_nether", "the_end": "world_the_end", "end": "world_the_end"}.get(route_dimension)
    if other_world:
        # Route steps that start in the Nether or the End were set up in the lane
        # overworld (run_a); honour the route dimension so the step tests its activity.
        spec["dimension"] = other_world
    return_home = (isolate.get("done_spec") or {}).get("kind") == "home_with"
    placeholder = isinstance(position, dict) and bool(position.pop("placeholder_xz", False))
    if placeholder and return_home and not other_world:
        # Return-home steps start at the route's 0,0 placeholder, not lane spawn (fixes
        # instant pass). A deep route y (diamond_return: 0,-59,0) is kept so the helper
        # starts at depth, as the route plan says; trip-setup finds a deep stand there.
        # Otherwise stand on the surface (neighbours tried if the column is bad).
        route_y = position.pop("route_y", None)
        x, z = float(position["x"]), float(position["z"])
        if route_y is not None and float(route_y) < 0:
            spec["position"] = {"x": x + 0.5, "y": float(route_y), "z": z + 0.5, "route_y": float(route_y)}
        else:
            ok, reason, pos = _place_on_ground(lt, lane, int(x), int(z))
            if not ok:
                return False, reason
            spec["position"] = pos
    elif placeholder:
        route_y = position.pop("route_y", None)
        x, z = spot
        if other_world:
            y = float(route_y) if route_y is not None else 70.0
            pos = {"x": x + 0.5, "y": y, "z": z + 0.5}
        else:
            lt.move_to(lane, spot)
            if route_y is not None and float(route_y) < 0:
                pos = {"x": x + 0.5, "y": float(route_y), "z": z + 0.5, "route_y": float(route_y)}
            else:
                ok, reason, pos = _place_on_ground(lt, lane, x, z)
                if not ok:
                    return False, reason
        if route_y is not None and float(route_y) < 0:
            pos["route_y"] = float(route_y)
        elif float(pos["y"]) < 0:
            pos["route_y"] = float(pos["y"])
        spec["position"] = pos
    elif not spec.get("position"):
        x, z = spot
        if other_world:
            y = 70.0 if other_world == "world_nether" else 64.0
            spec["position"] = {"x": x + 0.5, "y": float(y), "z": z + 0.5}
        else:
            lt.move_to(lane, spot)
            ok, reason, pos = _place_on_ground(lt, lane, x, z)
            if not ok:
                return False, reason
            spec["position"] = pos
    if other_world:
        # The plugin sets difficulty on the lane overworld before moving the helper,
        # so the Nether/End kept the server default (fix-loop-4 ender_kill_dragon:
        # "difficulty wanted easy got normal"). Set it on the target world first.
        wanted = str((spec.get("world") or {}).get("difficulty") or "easy").lower()
        dim_id = {"world_nether": "minecraft:the_nether", "world_the_end": "minecraft:the_end"}[other_world]
        lt.rcon(lt.CONTAINER, "execute", "in", dim_id, "run", "difficulty", wanted)
    lane_dir = lt.state_dir(lane.data, lane.name)
    spec_path = lane_dir / "trip-setup.json"
    result_path = lane_dir / "trip-setup-result.json"
    write_trip_setup(spec_path, spec)
    result_path.unlink(missing_ok=True)
    response = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "trip-setup")
    text = lt.clean(response.stdout or response.stderr)
    time.sleep(0.5)
    ok, errors = read_setup_result(result_path)
    if not ok and other_world == "world_nether" and any("no safe stand" in e for e in errors):
        # The plugin only searches 32 blocks around the requested column for a Nether
        # stand below the roof (fix-loop-4: "no safe stand at 0 0 / -32 -48 in world_nether").
        # Retry from other Nether columns before giving up.
        base = dict(spec.get("position") or {"x": -31.5, "y": 70.0, "z": -47.5})
        for dx, dz in ((64, 0), (-64, 0), (0, 64), (0, -64), (128, 128), (-128, 128), (128, -128), (-128, -128), (256, 0), (0, 256)):
            spec["position"] = {**base, "x": float(base["x"]) + dx, "z": float(base["z"]) + dz}
            write_trip_setup(spec_path, spec)
            result_path.unlink(missing_ok=True)
            response = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "trip-setup")
            text = lt.clean(response.stdout or response.stderr)
            time.sleep(0.5)
            ok, errors = read_setup_result(result_path)
            if ok or not any("no safe stand" in e for e in errors):
                break
    if not ok:
        reason = "; ".join(errors) if errors else text or "trip-setup failed"
        return False, reason
    if "Trip setup OK" not in text and "Trip setup failed" in text:
        return False, text
    return True, ""