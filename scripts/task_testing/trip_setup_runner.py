from __future__ import annotations

import json
import time
from pathlib import Path
from typing import Any

from .setup import normalize_trip_setup, read_setup_result, write_trip_setup


def apply_trip_setup(lane, isolate: dict[str, Any], spot: tuple[int, int], lt) -> tuple[bool, str]:
    """Reset lane, place helper, apply plan setup via plugin; verify before the trip clock."""
    lt.prepare_lane(lane)
    dimension = str(isolate.get("dimension") or lane.name)
    spec = normalize_trip_setup(isolate, dimension=dimension)
    position = spec.get("position")
    route_dimension = str(spec.pop("route_dimension", "overworld") or "overworld").lower()
    other_world = {"nether": "the_nether", "the_nether": "the_nether", "the_end": "the_end", "end": "the_end"}.get(route_dimension)
    if other_world:
        # Route steps that start in the Nether or the End were set up in the lane
        # overworld (run_a); honour the route dimension so the step tests its activity.
        spec["dimension"] = other_world
    if isinstance(position, dict) and position.pop("placeholder_xz", False):
        route_y = position.pop("route_y", None)
        x, z = spot
        if other_world:
            y = float(route_y) if route_y is not None else 70.0
        else:
            lt.move_to(lane, spot)
            # Deep starts (negative route y) keep their depth; otherwise stand on the surface.
            y = float(route_y) if route_y is not None and float(route_y) < 0 else float(lt.ground(lane, x, 64, z))
        spec["position"] = {"x": x + 0.5, "y": y, "z": z + 0.5}
    elif not spec.get("position"):
        x, z = spot
        if other_world:
            y = 70.0 if other_world == "the_nether" else 64.0
        else:
            lt.move_to(lane, spot)
            y = lt.ground(lane, x, 64, z)
        spec["position"] = {"x": x + 0.5, "y": float(y), "z": z + 0.5}
    lane_dir = lt.state_dir(lane.data, lane.name)
    spec_path = lane_dir / "trip-setup.json"
    result_path = lane_dir / "trip-setup-result.json"
    write_trip_setup(spec_path, spec)
    result_path.unlink(missing_ok=True)
    response = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "trip-setup")
    text = lt.clean(response.stdout or response.stderr)
    time.sleep(0.5)
    ok, errors = read_setup_result(result_path)
    if not ok:
        reason = "; ".join(errors) if errors else text or "trip-setup failed"
        return False, reason
    if "Trip setup OK" not in text and "Trip setup failed" in text:
        return False, text
    return True, ""