from __future__ import annotations

import math
import os
import statistics
from .history import load_history
from .plans import StepPlan, TaskPlan

FULL_HARD_CAP = int(os.environ.get("TASK_TEST_FULL_CAP_SECONDS", "900"))
TIMEOUT_MULTIPLIER = float(os.environ.get("TASK_TEST_TIMEOUT_MULTIPLIER", "2"))
GENEROUS_MULTIPLIER = float(os.environ.get("TASK_TEST_GENEROUS_MULTIPLIER", "4"))
ABSOLUTE_MAX_STEP_SEC = int(os.environ.get("TASK_TEST_MAX_STEP_SECONDS", "180"))
GENEROUS_MAX_STEP_SEC = int(os.environ.get("TASK_TEST_GENEROUS_MAX_SECONDS", "480"))
MIN_STEP_SEC = int(os.environ.get("TASK_TEST_MIN_STEP_SECONDS", "45"))
CAP_TIGHTEN_MIN_RUNS = int(os.environ.get("TASK_TEST_CAP_TIGHTEN_RUNS", "6"))
CAP_RUNTIME_PADDING = float(os.environ.get("TASK_TEST_CAP_RUNTIME_PADDING", "1.35"))

# Legacy alias for tests/docs that referenced a single global step cap.
STEP_HARD_CAP = ABSOLUTE_MAX_STEP_SEC


def step_tight_cap(expected_sec: float) -> int:
    """Target cap once timings are known: ~multiplier × estimate, clamped to ABSOLUTE_MAX_STEP_SEC."""
    raw = int(math.ceil(max(1.0, expected_sec) * TIMEOUT_MULTIPLIER))
    return max(MIN_STEP_SEC, min(raw, ABSOLUTE_MAX_STEP_SEC))


def step_generous_cap(expected_sec: float) -> int:
    """Early-pass cap: max(2× estimate, estimate + 60s), clamped to GENEROUS_MAX_STEP_SEC."""
    est = max(1.0, expected_sec)
    raw = int(math.ceil(max(est * TIMEOUT_MULTIPLIER, est + 60.0)))
    return max(MIN_STEP_SEC, min(raw, GENEROUS_MAX_STEP_SEC))


def step_hard_cap(expected_sec: float) -> int:
    """Display default (tight target); runtime uses step_enforced_cap when task context is available."""
    return step_tight_cap(expected_sec)


def _completed_step_seconds(task_id: str | None, step_id: str | None) -> list[float]:
    if not task_id:
        return []
    rows = [
        row
        for row in load_history()
        if row.get("mode") == "step"
        and row.get("success")
        and row.get("task_id") == task_id
        and (step_id is None or row.get("step_id") == step_id)
    ]
    times: list[float] = []
    for row in rows:
        seconds = row.get("seconds")
        if seconds is not None and float(seconds) > 0:
            times.append(float(seconds))
    return times


def step_enforced_cap(
    expected_sec: float,
    *,
    task_id: str | None = None,
    step_id: str | None = None,
) -> int:
    """Kill timeout for a step: generous until enough successes, then tighten toward estimate."""
    generous = step_generous_cap(expected_sec)
    tight = step_tight_cap(expected_sec)
    if not task_id:
        return generous
    samples = _completed_step_seconds(task_id, step_id)
    if len(samples) < CAP_TIGHTEN_MIN_RUNS:
        return generous
    runtime_anchor = statistics.quantiles(samples, n=10)[8]  # ~p90
    from_data = int(math.ceil(runtime_anchor * CAP_RUNTIME_PADDING))
    return max(tight, min(generous, from_data))


def isolate_timeout_seconds(
    step: StepPlan,
    isolate: dict,
    *,
    task_id: str | None = None,
) -> tuple[int, int, int]:
    """Return (enforced_timeout, expected_sec, hard_cap_sec). hard_cap_sec is the enforced kill ceiling."""
    expected = int(step.expected_sec)
    hard = step_enforced_cap(step.expected_sec, task_id=task_id, step_id=step.id)
    catalog = int(isolate["timeout"]) if isolate.get("timeout") is not None else hard
    enforced = min(catalog, hard) if catalog else hard
    return enforced, expected, hard


def cap_for_mode(
    mode: str,
    *,
    expected_sec: float | None = None,
    task_id: str | None = None,
    step_id: str | None = None,
) -> int:
    if mode == "full":
        return FULL_HARD_CAP
    if expected_sec is not None:
        return step_enforced_cap(expected_sec, task_id=task_id, step_id=step_id)
    return GENEROUS_MAX_STEP_SEC


def bounded_timeout(plan_seconds: int, mode: str, *, expected_sec: float | None = None) -> tuple[int, int]:
    cap = cap_for_mode(mode, expected_sec=expected_sec)
    return min(plan_seconds, cap), plan_seconds


def catalog_violations(plans: dict[str, TaskPlan]) -> list[str]:
    """Step isolates whose catalog timeout exceeds the generous enforced cap."""
    issues: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            iso = step.isolate or {}
            if not iso or iso.get("timeout") is None:
                continue
            hard = step_enforced_cap(step.expected_sec, task_id=task_id, step_id=step.id)
            step_timeout = int(iso["timeout"])
            if step_timeout > hard:
                issues.append(
                    f"{task_id} step '{step.id}' isolate timeout {step_timeout}s > "
                    f"enforced cap {hard}s (estimate {step.expected_sec}s)"
                )
    return issues


def catalog_estimate_notes(plans: dict[str, TaskPlan]) -> list[str]:
    """Steps whose tight target (2×) exceeds ABSOLUTE_MAX — informational once generous caps apply."""
    notes: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            raw = step.expected_sec * TIMEOUT_MULTIPLIER
            if raw > ABSOLUTE_MAX_STEP_SEC + 0.01:
                notes.append(
                    f"{task_id} step '{step.id}' tight cap (2× est) would be {raw:.0f}s > "
                    f"{ABSOLUTE_MAX_STEP_SEC}s — generous cap applies until "
                    f"{CAP_TIGHTEN_MIN_RUNS} successful runs, then tightens from history"
                )
    return notes


def catalog_cap_calibration_notes(plans: dict[str, TaskPlan]) -> list[str]:
    """Per-step cap phase (generous vs calibrated) for validate output."""
    notes: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            n = len(_completed_step_seconds(task_id, step.id))
            enforced = step_enforced_cap(step.expected_sec, task_id=task_id, step_id=step.id)
            phase = "generous" if n < CAP_TIGHTEN_MIN_RUNS else "calibrated"
            notes.append(
                f"{task_id}:{step.id} cap={enforced}s ({phase}, {n}/{CAP_TIGHTEN_MIN_RUNS} successes)"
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