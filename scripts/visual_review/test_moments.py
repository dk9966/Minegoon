from moments import detect


def test_flags_stood_still_and_failed_step():
    timeline = [{"at": 0, "block": [0, 64, 0], "health": 20, "have": 0}] * 8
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