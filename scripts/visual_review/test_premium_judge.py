import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from visual_review.premium_judge import (
    PremiumJudgeConfig,
    build_pass_summary,
    evidence_hash,
    select_candidates,
)


def test_selects_failures_over_success():
    config = PremiumJudgeConfig(True, "test/model", 2.0, 5, 2, True)
    records = [
        {
            "task": "a",
            "repeat": 1,
            "success": True,
            "visual_review": {
                "issues": [{"waste_score": 50, "summary": "slow", "moment": {"kind": "slow_step"}}]
            },
        },
        {
            "task": "b",
            "repeat": 1,
            "success": False,
            "outcome": "timeout",
            "visual_review": {
                "issues": [{"waste_score": 10, "summary": "stuck", "moment": {"kind": "no_progress"}}]
            },
        },
    ]
    picked = select_candidates(records, config)
    assert picked[0]["trip_key"] == "b:r1"


def test_cache_hash_stable():
    packet = {"cheap_summary": "x", "snapshot_text": "y", "moment_kind": "fail"}
    assert evidence_hash("model/a", packet) == evidence_hash("model/a", packet)


def test_pass_summary_groups():
    judgments = [
        {
            "trip_key": "t:r1",
            "premium": {"root_cause": "Stood still", "fix_proposal": "Add path", "quality_pass": False},
        },
        {
            "trip_key": "t:r2",
            "premium": {"root_cause": "Stood still", "fix_proposal": "Add path", "quality_pass": False},
        },
    ]
    summary = build_pass_summary(judgments)
    assert summary["recurring_issues"][0]["count"] == 2


if __name__ == "__main__":
    test_selects_failures_over_success()
    test_cache_hash_stable()
    test_pass_summary_groups()
    print("test_premium_judge ok")