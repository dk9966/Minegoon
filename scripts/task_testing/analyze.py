from __future__ import annotations

import re
from typing import Any

from .plans import StepPlan, TaskPlan


def match_step_durations(events: list[dict], plan: TaskPlan) -> list[dict]:
    """Align done events to plan steps using done_match."""
    if not plan.steps:
        return []
    results: list[dict] = []
    step_start = 0
    step_index = 0
    for event in events:
        at = int(event.get("at", 0))
        if event.get("kind") == "plan":
            step_start = at
        if event.get("kind") != "done":
            continue
        detail = event.get("detail", "")
        while step_index < len(plan.steps):
            step = plan.steps[step_index]
            if step.done_match and step.done_match.lower() not in detail.lower():
                step_index += 1
                continue
            duration = max(1, at - step_start)
            expected = step.expected_sec
            ratio = duration / expected if expected else 0
            results.append({
                "step_id": step.id,
                "label": step.label,
                "duration_sec": duration,
                "expected_sec": expected,
                "ratio": round(ratio, 2),
                "slow": ratio >= 3.0 if expected else False,
                "matched_detail": detail,
            })
            step_index += 1
            step_start = at
            break
    return results


def first_wrong(record: dict) -> str:
    review = record.get("visual_review") or {}
    issues = sorted(
        review.get("issues", review.get("failures", [])),
        key=lambda row: -float((row.get("moment") or {}).get("waste_score", row.get("waste_score", 0))),
    )
    for row in issues:
        summary = row.get("summary")
        if summary and not summary.startswith("vision review skipped"):
            return str(summary)
    if record.get("reason"):
        return str(record["reason"])
    if record.get("stood_still"):
        return str(record["stood_still"])
    for event in reversed(record.get("events") or []):
        if event.get("kind") == "failed":
            return str(event.get("detail", ""))
    return ""


def top_waster(record: dict) -> str:
    review = record.get("visual_review") or {}
    ranked = review.get("time_wasters") or []
    if ranked:
        return str(ranked[0].get("summary", ""))
    return first_wrong(record)