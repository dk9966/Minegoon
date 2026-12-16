"""Build harness TaskPlans from server/src/main/resources/route-plans.yml."""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

import yaml

from .plans import StepPlan, TaskPlan, WorldProfile, load_catalog

ROOT = Path(__file__).resolve().parents[2]
ROUTE_PLANS = ROOT / "server" / "src/main/resources/route-plans.yml"

SKIP_ROUTES = frozenset({"suite_diamond"})
SKIP_STEP_TITLES = frozenset({"Full diamond trip"})
# Peaceful lab: keep definitions, skip runs (see catalog defer).
DEFER_ROUTES = frozenset(
    {
        "suite_string",
        "ender_blaze_rods",
        "ender_piglin_pearls",
    }
)

HOTBAR = {f"hotbar.{i}": i for i in range(9)}
INV = {f"inventory.{i}": i for i in range(9, 36)}
ARMOR = {
    "armor.head": "head",
    "armor.helmet": "head",
    "armor.chest": "chest",
    "armor.chestplate": "chest",
    "armor.legs": "legs",
    "armor.leggings": "legs",
    "armor.feet": "feet",
    "armor.boots": "feet",
    "off_hand": "offhand",
    "offhand": "offhand",
}

DONE_ITEM = re.compile(
    r"(?:≥|>=)?\s*(\d+)\s+([a-z][a-z0-9_]*)",
    re.IGNORECASE,
)
DONE_ONE = re.compile(r"(?:≥|>=)?\s*1\s+([a-z][a-z0-9_]*)", re.IGNORECASE)


def _slug(title: str) -> str:
    s = re.sub(r"[^a-z0-9]+", "_", title.lower()).strip("_")
    return s or "step"


def _parse_done(done: str, fallback_item: str | None, fallback_count: int) -> tuple[str, int]:
    text = done.replace("minecraft:", "").lower()
    for pat in (DONE_ITEM, DONE_ONE):
        m = pat.search(text)
        if m:
            return m.group(2), int(m.group(1))
    if " in hotbar" in text:
        word = text.split(" in hotbar")[0].strip().split()[-1]
        return word, 1
    if fallback_item:
        return fallback_item, fallback_count
    return "oak_log", 1


def route_state_to_setup(state: dict[str, Any], *, lane_dimension: str) -> dict[str, Any]:
    """Convert route-plans state block to catalog isolate.setup / trip-setup."""
    inventory: dict[str, Any] = {"slots": []}
    armor: dict[str, Any] = {}
    for entry in state.get("items") or []:
        item_id = str(entry["id"]).replace("minecraft:", "")
        count = int(entry.get("count", 1))
        slot_key = str(entry.get("slot", "hotbar.0"))
        damage = None
        if entry.get("durability_pct") is not None:
            damage = 0  # full durability; plugin treats missing as fresh
        if slot_key in HOTBAR or slot_key in INV:
            idx = HOTBAR.get(slot_key, INV.get(slot_key))
            row: dict[str, Any] = {"index": idx, "item": item_id, "count": count}
            if damage is not None:
                row["damage"] = damage
            inventory["slots"].append(row)
        elif slot_key in ARMOR:
            armor[ARMOR[slot_key]] = item_id if count == 1 else {"item": item_id, "count": count}
        else:
            inventory["slots"].append({"index": 0, "item": item_id, "count": count})

    if armor:
        inventory["armor"] = armor

    world: dict[str, Any] = {"difficulty": "peaceful"}
    time_key = state.get("time", "day")
    world["time"] = 1000 if str(time_key).lower() == "day" else 13000
    if state.get("clear_weather", True):
        world["weather"] = "clear"

    setup: dict[str, Any] = {
        "dimension": lane_dimension,
        "world": world,
        "vitals": {
            "health": float(state.get("health", 20)),
            "food": int(state.get("food", 20)),
            "saturation": float(state.get("saturation", 5)),
        },
    }
    if inventory.get("slots") or inventory.get("armor"):
        setup["inventory"] = inventory

    pos = state.get("position") or {}
    at = pos.get("at", "spawn")
    if at == "coords" and pos.get("x") is not None:
        setup["position"] = {
            "x": float(pos["x"]),
            "y": float(pos["y"]),
            "z": float(pos["z"]),
        }
    # spawn / spread: harness supplies coords after prepare_lane

    return setup


def _profile_for(route_id: str, state: dict[str, Any]) -> str:
    dim = str(state.get("dimension", "overworld")).lower()
    if route_id.startswith("ender_") or dim in ("nether", "the_nether", "end", "the_end"):
        return "full_dimensions"
    if route_id.startswith("diamond_") or "diamond" in route_id:
        return "full_dimensions"
    return "full_dimensions" if dim != "overworld" else "overworld_flat"


def _activity(route_id: str, title: str) -> str:
    t = title.lower()
    if "smelt" in t or "craft" in t or "pack" in t:
        return "mining"
    if "mine" in t or "cobble" in t or "iron" in t or "coal" in t or "diamond" in t:
        return "mining"
    if "descend" in route_id or "descend" in t or "fortress" in t or "stronghold" in t:
        return "explore_navigate"
    if "return" in route_id:
        return "return_pathing"
    if "portal" in t or "place" in t:
        return "building_placing"
    if "bread" in t or "wheat" in t:
        return "farming"
    if "beef" in t or "cow" in t or "bed" in t or "sheep" in t or "dragon" in t:
        return "combat"
    if "pearl" in t or "barter" in t:
        return "trading_bartering"
    return "explore_navigate"


def load_route_tasks() -> tuple[dict[str, WorldProfile], dict[str, TaskPlan]]:
    """Profiles from catalog; tasks from route-plans steps."""
    profiles, _legacy = load_catalog()
    raw = yaml.safe_load(ROUTE_PLANS.read_text())
    routes = raw.get("routes") or {}
    tasks: dict[str, TaskPlan] = {}

    for route_id, route in sorted(routes.items()):
        if route_id in SKIP_ROUTES:
            continue
        goal = route.get("goal") or {}
        goal_item = goal.get("item")
        goal_count = int(goal.get("count", 1))
        steps_yaml = route.get("steps") or []
        if not steps_yaml and route.get("estimate_seconds"):
            continue

        defer = None
        if route_id in DEFER_ROUTES:
            defer = f"peaceful: {route_id} needs hostiles or spiders (definitions kept)"

        for index, step in enumerate(steps_yaml):
            title = step.get("title", f"step {index + 1}")
            if title in SKIP_STEP_TITLES:
                continue
            task_id = f"{route_id}__{index}"
            state = step.get("state") or {}
            lane_dim = "run_a"  # overwritten per lane in trip_setup_runner
            setup = route_state_to_setup(state, lane_dimension=lane_dim)
            item, count = _parse_done(str(step.get("done", "")), goal_item, goal_count)
            est = float(step.get("estimate_seconds", 60))
            profile_name = _profile_for(route_id, state)
            profile = profiles.get(profile_name) or profiles["full_dimensions"]

            isolate = {
                "count": count,
                "item": item,
                "spot": "spawn",
                "setup": setup,
                "said": step.get("where") or route.get("summary"),
            }

            tasks[task_id] = TaskPlan(
                id=task_id,
                profile=profile,
                full={},
                steps=(
                    StepPlan(
                        id="run",
                        label=title,
                        expected_sec=est,
                        done_match=item,
                        isolate=isolate,
                        activity=_activity(route_id, title),
                    ),
                ),
                enabled=defer is None,
                group="dragon" if route_id.startswith("ender_") else None,
                defer=defer,
            )

    return profiles, tasks


def plans_source() -> str:
    import yaml as _yaml

    catalog = _yaml.safe_load((ROOT / "harness/task-plans/catalog.yaml").read_text())
    status = catalog.get("plans_status") or {}
    return str(status.get("source", "catalog"))


def load_task_plans() -> tuple[dict[str, WorldProfile], dict[str, TaskPlan]]:
    if plans_source() == "route-plans":
        return load_route_tasks()
    return load_catalog()