import sys
import tempfile
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from visual_review.baselines import record, save, slow_step
from visual_review.moments import detect


def test_flags_stood_still_and_failed_step():
    timeline = [{"at": i * 5, "block": [0, 64, 0], "health": 20, "have": 0} for i in range(8)]
    events = [{"kind": "failed", "detail": "no way out", "at": 60}]
    moments = detect(
        outcome="blocked",
        reason="stuck",
        deaths=0,
        stood_still="stood on one block for about 120s",
        events=events,
        timeline=timeline,
        goal_item="raw_iron",
        goal_count=3,
    )
    kinds = {moment.kind for moment in moments}
    assert "stood_still" in kinds
    assert "failed_step" in kinds


def test_health_drop():
    timeline = [
        {"at": 0, "block": [0, 64, 0], "health": 20},
        {"at": 5, "block": [1, 64, 0], "health": 8},
    ]
    moments = detect(
        outcome="blocked",
        reason="hurt",
        deaths=0,
        stood_still="",
        events=[],
        timeline=timeline,
        goal_item="beef",
        goal_count=1,
    )
    assert any(moment.kind == "health_drop" for moment in moments)


def test_path_efficiency():
    positions = [(0, 64, 0), (15, 64, 0), (30, 64, 0), (15, 64, 0), (0, 64, 0), (12, 64, 0), (0, 64, 0)]
    timeline = [
        {"at": at, "block": list(block), "health": 20, "have_stone": 0}
        for at, block in zip(range(0, 70, 10), positions * 3)
    ]
    moments = detect(
        outcome="timeout",
        reason="",
        deaths=0,
        stood_still="",
        events=[],
        timeline=timeline,
        goal_item="stone",
        goal_count=8,
    )
    assert any(moment.kind == "path_efficiency" for moment in moments)


def test_slow_step_uses_baseline():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        save(root, {})
        task = "stone"
        step = "mine cobblestone"
        for value in (30, 32, 31, 29):
            record(root, task, step, float(value))
        events = [
            {"kind": "plan", "detail": "mine", "at": 0},
            {"kind": "done", "detail": step, "at": 120},
        ]
        assert slow_step(root, task, step, 120.0)[0]
        moments = detect(
            outcome="done",
            reason="",
            deaths=0,
            stood_still="",
            events=events,
            timeline=[{"at": 0, "block": [0, 64, 0]}, {"at": 120, "block": [1, 64, 0]}],
            goal_item="stone",
            goal_count=8,
            task_id=task,
            trip_seconds=120,
            baselines_root=root,
            sample_seconds=90,
        )
        assert any(moment.kind == "slow_step" for moment in moments)


def test_periodic_on_success():
    moments = detect(
        outcome="done",
        reason="",
        deaths=0,
        stood_still="",
        events=[],
        timeline=[{"at": 0, "block": [0, 64, 0]}, {"at": 180, "block": [1, 64, 0]}],
        goal_item="stone",
        goal_count=1,
        trip_seconds=180,
        sample_seconds=60,
    )
    assert any(moment.kind == "periodic" for moment in moments)


if __name__ == "__main__":
    test_flags_stood_still_and_failed_step()
    test_health_drop()
    test_path_efficiency()
    test_slow_step_uses_baseline()
    test_periodic_on_success()
    print("moments ok")