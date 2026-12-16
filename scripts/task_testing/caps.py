from __future__ import annotations

import os

from .plans import TaskPlan

# Hard ceilings — the harness always kills at these, regardless of catalog values.
STEP_HARD_CAP = int(os.environ.get("TASK_TEST_STEP_CAP_SECONDS", "180"))
FULL_HARD_CAP = int(os.environ.get("TASK_TEST_FULL_CAP_SECONDS", "900"))


def cap_for_mode(mode: str) -> int:
    return FULL_HARD_CAP if mode == "full" else STEP_HARD_CAP


def bounded_timeout(plan_seconds: int, mode: str) -> tuple[int, int]:
    """Return (enforced_timeout, plan_seconds). plan_seconds may exceed cap (flagged in validate)."""
    cap = cap_for_mode(mode)
    return min(plan_seconds, cap), plan_seconds


def catalog_violations(plans: dict[str, TaskPlan]) -> list[str]:
    """Step isolates whose catalog timeout exceeds the hard cap (split the step in YAML)."""
    issues: list[str] = []
    for task_id, plan in plans.items():
        if not plan.enabled:
            continue
        for step in plan.steps:
            iso = step.isolate or {}
            if not iso:
                continue
            step_timeout = int(iso.get("timeout", 0))
            if step_timeout > STEP_HARD_CAP:
                issues.append(
                    f"{task_id} step '{step.id}' isolate timeout {step_timeout}s > "
                    f"STEP_HARD_CAP {STEP_HARD_CAP}s — split into smaller steps"
                )
    return issues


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