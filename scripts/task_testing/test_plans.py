import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.analyze import match_step_durations
from task_testing.caps import STEP_HARD_CAP, catalog_violations
from task_testing.failure_memory import ensure_harness_db, export_counts, record_from_trip
from task_testing.progress_store import append_trip, build_trip_record
from task_testing.plans import load_catalog


def test_catalog_loads():
    _profiles, tasks = load_catalog()
    assert "stone-pick" in tasks
    assert tasks["skill-stone"].enabled
    dragon = [task_id for task_id, plan in tasks.items() if plan.group == "dragon"]
    assert len(dragon) == 8
    assert all(not tasks[task_id].enabled for task_id in dragon)
    assert not catalog_violations(tasks), catalog_violations(tasks)


def test_dragon_tasks_are_standalone_steps():
    _profiles, tasks = load_catalog()
    for task_id in ("nether-portal", "dragon-fight"):
        plan = tasks[task_id]
        assert plan.group == "dragon"
        assert len(plan.steps) == 1
        assert plan.steps[0].isolate.get("timeout", 999) <= STEP_HARD_CAP


def test_full_e2e_cli_rejected():
    import subprocess

    result = subprocess.run(
        [sys.executable, str(SCRIPTS / "task_tests.py"), "1", "--full"],
        cwd=SCRIPTS,
        capture_output=True,
        text=True,
    )
    assert result.returncode == 2
    assert "not enabled" in result.stderr.lower()


def test_catalog_flags_over_cap():
    _profiles, tasks = load_catalog()
    over = dict(tasks)
    plan = over["stone-pick"]
    bad_step = plan.steps[0]
    over["stone-pick"] = plan.__class__(
        plan.id,
        plan.profile,
        plan.full,
        (
            bad_step.__class__(
                bad_step.id,
                bad_step.label,
                bad_step.expected_sec,
                bad_step.done_match,
                {**bad_step.isolate, "timeout": STEP_HARD_CAP + 60},
            ),
            *plan.steps[1:],
        ),
        plan.enabled,
    )
    assert catalog_violations(over)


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


def test_progress_record_shape():
    import tempfile

    enriched = {
        "task_id": "skill-stone",
        "task": "skill-stone",
        "mode": "full",
        "repeat": 1,
        "iteration_rev": "abc",
        "success": False,
        "outcome": "timeout",
        "seconds": 90,
        "deaths": 1,
        "model_calls": 2,
        "first_wrong": "stuck",
        "top_waster": "looped path",
        "visual_review": {"cost_usd": 0.01, "issues": []},
        "step_timings": [],
    }
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp)
        record = build_trip_record(enriched=enriched, out=out, pass_id="test")
        assert record["trip_key"] == "test:skill-stone:full:full:r1"
        assert record["deaths"] == 1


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
    test_dragon_tasks_are_standalone_steps()
    test_full_e2e_cli_rejected()
    test_catalog_flags_over_cap()
    test_match_steps()
    test_progress_record_shape()
    test_failure_memory_learns()
    print("task_testing ok")