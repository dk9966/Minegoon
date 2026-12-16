import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.analyze import match_step_durations
from task_testing.failure_memory import ensure_harness_db, export_counts, record_from_trip
from task_testing.plans import load_catalog


def test_catalog_loads():
    _profiles, tasks = load_catalog()
    assert "stone-pick" in tasks
    assert tasks["skill-stone"].enabled
    assert not tasks["ender-dragon"].enabled


def test_match_steps():
    _profiles, tasks = load_catalog()
    plan = tasks["stone-pick"]
    events = [
        {"kind": "plan", "detail": "...", "at": 0},
        {"kind": "done", "detail": "mine oak log", "at": 40},
        {"kind": "done", "detail": "mine cobblestone", "at": 120},
    ]
    rows = match_step_durations(events, plan)
    assert rows[0]["step_id"] == "logs"
    assert rows[1]["step_id"] == "cobble"


def test_failure_memory_learns():
    ensure_harness_db()
    record_from_trip(
        {
            "success": False,
            "outcome": "timeout",
            "item": "cobblestone",
            "mode": "full",
            "first_wrong": "drowned",
            "top_waster": "walked in circles",
        },
        task_id="skill-stone",
        step_id=None,
    )
    assert export_counts() >= 1


if __name__ == "__main__":
    test_catalog_loads()
    test_match_steps()
    test_failure_memory_learns()
    print("task_testing ok")