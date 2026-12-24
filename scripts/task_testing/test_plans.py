import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.analyze import match_step_durations
from task_testing.caps import catalog_violations, step_generous_cap, step_hard_cap
from task_testing.failure_memory import ensure_harness_db, export_counts, record_from_trip
from task_testing.progress_store import append_trip, build_trip_record
from task_testing.plans import load_catalog


def test_general_suite_group_has_six_tasks():
    _profiles, tasks = load_catalog()
    general = sorted(task_id for task_id, plan in tasks.items() if plan.group == "general-suite" and plan.enabled)
    assert len(general) == 6, general


def test_catalog_loads():
    _profiles, tasks = load_catalog()
    assert "wooden-pick" in tasks
    assert tasks["skill-bedrock"].enabled
    assert tasks["stone-pick"].steps[0].activity == "mining"
    dragon = [task_id for task_id, plan in tasks.items() if plan.group == "dragon"]
    assert len(dragon) == 7
    assert tasks["end-enter"].enabled and tasks["dragon-fight"].enabled
    assert tasks["blaze-rods"].enabled and tasks["pearls-and-eyes"].enabled
    disabled_dragon = {task_id for task_id in dragon if not tasks[task_id].enabled}
    assert disabled_dragon <= {"nether-portal", "nether-fortress", "stronghold"}
    assert tasks["string-night"].enabled and not tasks["string-night"].defer
    assert "string-cobweb" in tasks and tasks["string-cobweb"].enabled
    assert not catalog_violations(tasks), catalog_violations(tasks)
    for task_id, plan in tasks.items():
        if not plan.enabled or task_id == "skill-bedrock":
            continue
        assert len(plan.steps) == 1, task_id
        assert plan.steps[0].activity, task_id


def test_dragon_tasks_are_standalone_steps():
    _profiles, tasks = load_catalog()
    for task_id in ("nether-portal", "dragon-fight"):
        plan = tasks[task_id]
        assert plan.group == "dragon"
        assert len(plan.steps) == 1
        iso = plan.steps[0].isolate or {}
        hard = step_hard_cap(plan.steps[0].expected_sec)
        assert int(iso.get("timeout", hard)) <= hard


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
    plan = over["wooden-pick"]
    bad_step = plan.steps[0]
    over["wooden-pick"] = plan.__class__(
        plan.id,
        plan.profile,
        plan.full,
        (
            bad_step.__class__(
                bad_step.id,
                bad_step.label,
                bad_step.expected_sec,
                bad_step.done_match,
                {**bad_step.isolate, "timeout": step_generous_cap(bad_step.expected_sec) + 60},
                bad_step.activity,
            ),
        ),
        plan.enabled,
        plan.group,
        plan.defer,
    )
    assert len(catalog_violations(over)) == 1


def test_match_steps():
    _profiles, tasks = load_catalog()
    if "stone-pick" not in tasks:
        return
    plan = tasks["stone-pick"]
    events = [
        {"kind": "plan", "detail": "...", "at": 0},
        {"kind": "done", "detail": "crafted stone_pickaxe", "at": 40},
    ]
    rows = match_step_durations(events, plan)
    assert rows[0]["step_id"] == "run"


def test_progress_record_shape():
    import tempfile

    enriched = {
        "task_id": "skill-bedrock",
        "task": "skill-bedrock",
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
        assert record["trip_key"] == "test:skill-bedrock:full:full:r1"
        assert record["deaths"] == 1


def test_home_with_requires_surface_y():
    from task_testing.goal_check import done_spec_problem

    spec = {"kind": "home_with", "item": "diamond", "count": 3, "radius": 8}
    deep = {
        "outcome": "done",
        "inventory": {"diamond": 3},
        "samples": [{"block": [-31, -9, -47]}, {"block": [-31, -9, -47]}],
    }
    assert "surface" in done_spec_problem(spec, deep)


def test_milestone_goal_check():
    from task_testing.goal_check import done_spec_problem

    spec = {"kind": "milestone", "id": "nether_fortress"}
    ok = {"outcome": "done", "chat": ["[harness] milestone:nether_fortress"]}
    assert done_spec_problem(spec, ok) == ""
    assert "not emitted" in done_spec_problem(spec, {"outcome": "done", "chat": []})


def test_milestone_passes_on_timeout_outcome():
    from task_testing.goal_check import done_spec_problem

    spec = {"kind": "milestone", "id": "ender_dragon"}
    record = {"outcome": "timeout", "chat": ["[harness] milestone:ender_dragon"], "calls": []}
    assert done_spec_problem(spec, record) == ""


def test_harness_deliver_check_rejects_say_spoof():
    from task_testing.goal_check import done_spec_problem

    spec = {"kind": "harness_check", "id": "deliver_logs"}
    spoofed = {
        "outcome": "done",
        "chat": ["[harness] check:deliver_logs"],
        "calls": [{"tool": "say", "args": '{"text": "[harness] check:deliver_logs"}'}],
    }
    assert "say tool" in done_spec_problem(spec, spoofed)


def test_harness_check_goal():
    from task_testing.goal_check import done_spec_problem

    spec = {"kind": "harness_check", "id": "starter_shelter"}
    assert done_spec_problem(spec, {"outcome": "timeout", "chat": ["[harness] check:starter_shelter"]}) == ""
    assert done_spec_problem(
        spec,
        {"outcome": "timeout", "chat": [], "harness_checks": ["starter_shelter"]},
    ) == ""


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
        task_id="wooden-pick",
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