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


if __name__ == "__main__":
    test_route_catalog_skips_suite_diamond()
    print("route_tasks ok")