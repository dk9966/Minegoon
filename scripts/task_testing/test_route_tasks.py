import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.route_tasks import SKIP_ROUTES, load_route_tasks


def test_route_catalog_skips_suite_diamond():
    _, tasks = load_route_tasks()
    assert "suite_diamond" in SKIP_ROUTES
    assert not any(task_id.startswith("suite_diamond__") for task_id in tasks)
    assert "suite_stone_pickaxe__0" in tasks
    assert tasks["suite_stone_pickaxe__0"].steps[0].isolate.get("setup")
    setup = tasks["suite_stone_pickaxe__0"].steps[0].isolate["setup"]
    assert setup["world"]["difficulty"] == "easy"
    assert tasks["suite_string__0"].enabled
    assert tasks["ender_blaze_rods__0"].enabled
    assert tasks["ender_piglin_pearls__0"].enabled


def _slot_indices(setup: dict) -> list[int]:
    slots = setup.get("inventory", {}).get("slots") or []
    return [int(s["index"]) for s in slots]


def _slot_item_totals(setup: dict) -> dict[str, int]:
    totals: dict[str, int] = {}
    for row in setup.get("inventory", {}).get("slots") or []:
        item = str(row["item"])
        totals[item] = totals.get(item, 0) + int(row.get("count", 1))
    return totals


def _assert_unique_slot_indices(setup: dict, task_id: str) -> None:
    indices = _slot_indices(setup)
    assert len(indices) == len(set(indices)), f"{task_id}: duplicate slot indices {indices}"


def test_diamond_route_inventory_slots():
    """Trip-setup slot rows must not collide; counts match route-plans (spread happens in TripSetup)."""
    _, tasks = load_route_tasks()
    for task_id in ("diamond_kit__0", "diamond_descend__0", "diamond_mine_three__0", "diamond_return__0"):
        setup = tasks[task_id].steps[0].isolate["setup"]
        _assert_unique_slot_indices(setup, task_id)

    descend = tasks["diamond_descend__0"].steps[0].isolate["setup"]
    totals = _slot_item_totals(descend)
    assert totals.get("iron_pickaxe") == 2
    assert totals.get("iron_sword") == 1
    assert totals.get("cobblestone") == 48
    assert totals.get("cooked_beef") == 6
    assert totals.get("water_bucket") == 1
    armor = descend.get("inventory", {}).get("armor") or {}
    assert armor.get("offhand") in ("shield", {"item": "shield", "count": 1})


if __name__ == "__main__":
    test_route_catalog_skips_suite_diamond()
    test_diamond_route_inventory_slots()
    print("route_tasks ok")