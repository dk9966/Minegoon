from __future__ import annotations

import math
import os

from .plans import StepPlan, TaskPlan

FULL_HARD_CAP = int(os.environ.get("TASK_TEST_FULL_CAP_SECONDS", "900"))
TIMEOUT_MULTIPLIER = float(os.environ.get("TASK_TEST_TIMEOUT_MULTIPLIER", "2"))
ABSOLUTE_MAX_STEP_SEC = int(os.environ.get("TASK_TEST_MAX_STEP_SECONDS", "180"))
MIN_STEP_SEC = int(os.environ.get("TASK_TEST_MIN_STEP_SECONDS", "45"))

# Legacy alias for tests/docs that referenced a single global step cap.
STEP_HARD_CAP = ABSOLUTE_MAX_STEP_SEC


def step_hard_cap(expected_sec: float) -> int:
    """Kill timeout for a step: ~multiplier × estimate, clamped to keep steps short."""
    raw = int(math.ceil(max(1.0, expected_sec) * TIMEOUT_MULTIPLIER))
    return max(MIN_STEP_SEC, min(raw, ABSOLUTE_MAX_STEP_SEC))


def isolate_timeout_seconds(step: StepPlan, isolate: dict) -> tuple[int, int, int]:
    """Return (enforced_timeout, expected_sec, hard_cap_sec)."""
    expected = int(step.expected_sec)
    hard = step_hard_cap(step.expected_sec)
    catalog = int(isolate["timeout"]) if isolate.get("timeout") is not None else hard
    enforced = min(catalog, hard)
    return enforced, expected, hard


def cap_for_mode(mode: str, *, expected_sec: float | None = None) -> int:
    if mode == "full":
        return FULL_HARD_CAP
    if expected_sec is not None:
        return step_hard_cap(expected_sec)
    return ABSOLUTE_MAX_STEP_SEC


def bounded_timeout(plan_seconds: int, mode: str, *, expected_sec: float | None = None) -> tuple[int, int]:
    cap = cap_for_mode(mode, expected_sec=expected_sec)
    return min(plan_seconds, cap), plan_seconds


def catalog_violations(plans: dict[str, TaskPlan]) -> list[str]:
    """Step isolates whose catalog timeout exceeds the per-step hard cap."""
    issues: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            iso = step.isolate or {}
            if not iso:
                continue
            hard = step_hard_cap(step.expected_sec)
            if iso.get("timeout") is None:
                continue
            step_timeout = int(iso["timeout"])
            if step_timeout > hard:
                issues.append(
                    f"{task_id} step '{step.id}' isolate timeout {step_timeout}s > "
                    f"hard cap {hard}s (expected_sec {step.expected_sec} × {TIMEOUT_MULTIPLIER})"
                )
    return issues


def catalog_estimate_notes(plans: dict[str, TaskPlan]) -> list[str]:
    """Steps whose estimate implies a higher cap than we allow (split or lower expected_sec)."""
    notes: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            raw = step.expected_sec * TIMEOUT_MULTIPLIER
            if raw > ABSOLUTE_MAX_STEP_SEC + 0.01:
                notes.append(
                    f"{task_id} step '{step.id}' expected_sec {step.expected_sec} × {TIMEOUT_MULTIPLIER} "
                    f"= {raw:.0f}s exceeds TASK_TEST_MAX_STEP_SECONDS {ABSOLUTE_MAX_STEP_SEC} "
                    f"— split step or reduce estimate"
                )
    return notes


def catalog_full_cap_notes(plans: dict[str, TaskPlan]) -> list[str]:
    """Full-run catalog timeouts above the harness cap (runtime clamps; informational)."""
    notes: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled or not plan.full:
            continue
        full_timeout = int(plan.full.get("timeout", 0))
        if full_timeout > FULL_HARD_CAP:
            notes.append(
                f"{task_id} full block timeout {full_timeout}s (future E2E; cap will be {FULL_HARD_CAP}s "
                f"via TASK_TEST_FULL_CAP_SECONDS when enabled)"
            )
    return notes