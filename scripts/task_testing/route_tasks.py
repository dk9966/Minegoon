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


# Route-plan item ids that are not Minecraft ids.
ITEM_ALIASES = {
    "raw_beef": "beef",
    "eye_of_ender": "ender_eye",
    "gold_helmet": "golden_helmet",
    "gold_chestplate": "golden_chestplate",
    "gold_leggings": "golden_leggings",
    "gold_boots": "golden_boots",
    "stone_pickaxes": "stone_pickaxe",
}


def alias_item(item: str) -> str:
    return ITEM_ALIASES.get(item, item)


_UNSTACKABLE_SUFFIXES = (
    "_pickaxe",
    "_sword",
    "_axe",
    "_shovel",
    "_hoe",
    "_bucket",
)
_UNSTACKABLE_EXACT = frozenset(
    {
        "shield",
        "bow",
        "crossbow",
        "trident",
        "fishing_rod",
        "flint_and_steel",
        "shears",
        "carrot_on_a_stick",
        "warped_fungus_on_a_stick",
        "elytra",
    }
)


def is_unstackable_item(item_id: str) -> bool:
    if item_id in _UNSTACKABLE_EXACT:
        return True
    if item_id.endswith("_boat") or item_id.endswith("_chest_boat"):
        return True
    if item_id.endswith(("_helmet", "_chestplate", "_leggings", "_boots")):
        return True
    return any(item_id.endswith(suffix) for suffix in _UNSTACKABLE_SUFFIXES)


def max_stack_size(item_id: str) -> int:
    return 1 if is_unstackable_item(item_id) else 64


def parse_done_spec(done: str) -> dict[str, Any]:
    """Describe a non-inventory done condition so the goal check can verify it."""
    text = done.replace("minecraft:", "").lower().strip()
    m = re.search(r"feet at y\s*(?:≤|<=)\s*(-?\d+)", text)
    if m:
        y = int(m.group(1))
        return {"kind": "y_at_most", "y": y, "said_hint": f"enter caves and reach mining depth at about y {y}"}
    m = re.search(r"helper in dimension (\w+)", text)
    if m:
        return {"kind": "dimension", "dimension": m.group(1)}
    if text.startswith("stone_pickaxe,"):
        # "stone_pickaxe, stone_axe, 2 stone_pickaxes, furnace placed or held": the goal is the kit.
        return {
            "kind": "items",
            "needs": [
                {"item": "stone_pickaxe", "count": 1},
                {"item": "stone_axe", "count": 1},
                {"item": "furnace", "count": 1},
            ],
        }
    if "diamond" in text and "spawn" in text:
        m = re.search(r"(\d+)\s+diamond", text)
        return {"kind": "home_with", "item": "diamond", "count": int(m.group(1)) if m else 1, "radius": 8}
    if "portal room" in text or "stronghold" in text and "located" in text:
        return {"kind": "milestone", "id": "stronghold"}
    if "fortress" in text and ("seen" in text or "marked" in text):
        return {"kind": "milestone", "id": "nether_fortress"}
    if "kill_dragon" in text or ("advancement" in text and "dragon" in text):
        return {"kind": "milestone", "id": "ender_dragon"}
    if "," in text:
        needs = []
        for part in text.split(","):
            part = part.strip().strip('"')
            m = re.match(r"(?:≥|>=)?\s*(\d+)?\s*([a-z][a-z0-9_]*)", part)
            if not m or "placed" in part and False:
                continue
            name = alias_item(m.group(2))
            if name in ("sword",):
                name = "any_sword"
            needs.append({"item": name, "count": int(m.group(1) or 1)})
        if needs:
            return {"kind": "items", "needs": needs}
    return {"kind": "unsupported", "why": done}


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
    used_slots: set[int] = set()
    next_slot = 0

    def take_slot(preferred: int) -> int:
        nonlocal next_slot
        slot = max(preferred, next_slot)
        while slot in used_slots:
            slot += 1
        if slot > 35:
            raise ValueError(f"no free inventory slot for item at preferred {preferred}")
        used_slots.add(slot)
        next_slot = slot + 1
        return slot

    def append_slot_row(index: int, item_id: str, amount: int, damage: int | None) -> None:
        row: dict[str, Any] = {"index": index, "item": item_id, "count": amount}
        if damage is not None:
            row["damage"] = damage
        inventory["slots"].append(row)

    for entry in state.get("items") or []:
        item_id = alias_item(str(entry["id"]).replace("minecraft:", ""))
        count = int(entry.get("count", 1))
        slot_key = str(entry.get("slot", "hotbar.0"))
        damage = None
        if entry.get("durability_pct") is not None:
            damage = 0  # full durability; plugin treats missing as fresh
        if slot_key in HOTBAR or slot_key in INV:
            preferred = HOTBAR.get(slot_key, INV.get(slot_key))
            if is_unstackable_item(item_id):
                for _ in range(count):
                    append_slot_row(take_slot(preferred), item_id, 1, damage)
            else:
                stack_max = max_stack_size(item_id)
                remaining = count
                while remaining > 0:
                    portion = min(remaining, stack_max)
                    append_slot_row(take_slot(preferred), item_id, portion, damage)
                    remaining -= portion
        elif slot_key in ARMOR:
            armor[ARMOR[slot_key]] = item_id if count == 1 else {"item": item_id, "count": count}
        else:
            append_slot_row(take_slot(0), item_id, count, damage)

    if armor:
        inventory["armor"] = armor

    world: dict[str, Any] = {"difficulty": "easy"}
    time_key = state.get("time", "day")
    world["time"] = 1000 if str(time_key).lower() == "day" else 13000
    if state.get("clear_weather", True):
        world["weather"] = "clear"

    setup: dict[str, Any] = {
        "dimension": lane_dimension,
        "route_dimension": str(state.get("dimension", "overworld")).lower(),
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
        if float(pos["x"]) == 0 and float(pos["z"]) == 0:
            # 0,0 is a placeholder in route-plans; the column at 0,0 has no safe surface
            # (bad_setup "no safe surface at 0 0"). Use the lane spawn column and keep y.
            setup["position"]["route_y"] = float(pos["y"])
            setup["position"]["placeholder_xz"] = True
    # spawn / spread: harness supplies coords after prepare_lane

    return setup


def _profile_for(route_id: str, state: dict[str, Any]) -> str:
    del route_id, state
    return "full_dimensions"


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

        for index, step in enumerate(steps_yaml):
            title = step.get("title", f"step {index + 1}")
            if title in SKIP_STEP_TITLES:
                continue
            task_id = f"{route_id}__{index}"
            state = step.get("state") or {}
            lane_dim = "run_a"  # overwritten per lane in trip_setup_runner
            setup = route_state_to_setup(state, lane_dimension=lane_dim)
            done_text = str(step.get("done", ""))
            item, count = _parse_done(done_text, goal_item, goal_count)
            item = alias_item(item)
            done_spec = None
            ask_step = False
            return_home_said = None
            low = done_text.lower()
            plain_item = re.search(r"(?:≥|>=)?\s*\d+\s+[a-z]", low) and "," not in low and "spawn" not in low
            if not plain_item and " in hotbar" not in low:
                done_spec = parse_done_spec(done_text)
                if done_spec.get("kind") == "items":
                    item, count = done_spec["needs"][0]["item"], done_spec["needs"][0]["count"]
                    ask_step = True
                elif done_spec.get("kind") == "home_with":
                    item, count = done_spec["item"], done_spec["count"]
                    # "get 3 diamond" finishes at once when the kit already holds them
                    # (fix-loop-4 diamond_return__0 done in 0s). Ask for the walk home.
                    return_home_said = f"bring the {count} {done_spec['item']} back to spawn"
                else:
                    # Not an inventory goal: never fall back to the route goal or oak_log.
                    item, count = "oak_log", 0
                    ask_step = True
            est = float(step.get("estimate_seconds", 60))
            profile_name = _profile_for(route_id, state)
            profile = profiles.get(profile_name) or profiles["full_dimensions"]

            isolate = {
                "count": count,
                "item": item,
                "spot": "spawn",
                "setup": setup,
            }
            if done_spec is not None:
                isolate["done_spec"] = done_spec
                isolate["done_text"] = done_text
            if return_home_said:
                isolate["said"] = return_home_said
            elif ask_step:
                # Ask for the named activity; use done_text for multi-item kit steps (fix-loop-2b iron kit).
                if done_spec and done_spec.get("kind") == "y_at_most":
                    isolate["said"] = done_spec.get("said_hint") or title
                else:
                    isolate["said"] = done_text if done_spec and done_spec.get("kind") == "items" else title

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
                enabled=True,
                group="dragon" if route_id.startswith("ender_") else None,
                defer=None,
            )

    return profiles, tasks


def plans_source() -> str:
    import yaml as _yaml

    catalog = _yaml.safe_load((ROOT / "harness/task-plans/catalog.yaml").read_text())
    status = catalog.get("plans_status") or {}
    return str(status.get("source", "catalog"))


def load_task_plans() -> tuple[dict[str, WorldProfile], dict[str, TaskPlan]]:
    profiles, catalog_tasks = load_catalog()
    if plans_source() == "route-plans":
        _, route_tasks = load_route_tasks()
        merged = dict(route_tasks)
        for task_id, plan in catalog_tasks.items():
            if plan.group in ("general", "general-suite"):
                merged[task_id] = plan
        return profiles, merged
    return profiles, catalog_tasks