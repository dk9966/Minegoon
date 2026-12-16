from __future__ import annotations

import statistics
from collections import defaultdict

from .history import load_history


def calibration_notes(*, min_runs: int = 6, high_ratio: float = 1.75, low_ratio: float = 0.4) -> list[str]:
    """Suggest expected_sec updates when completed trips consistently beat or miss estimates."""
    rows = [row for row in load_history() if row.get("mode") == "step" and row.get("success")]
    by_step: dict[str, list[dict]] = defaultdict(list)
    for row in rows:
        key = f"{row.get('task_id')}:{row.get('step_id')}"
        by_step[key].append(row)

    notes: list[str] = []
    for key, items in sorted(by_step.items()):
        if len(items) < min_runs:
            continue
        ratios: list[float] = []
        for row in items:
            expected = row.get("expected_sec") or row.get("estimated_sec")
            seconds = row.get("seconds")
            if not expected or not seconds:
                continue
            ratios.append(float(seconds) / float(expected))
        if len(ratios) < min_runs:
            continue
        median = statistics.median(ratios)
        est = items[-1].get("expected_sec")
        if median > high_ratio:
            suggested = int(statistics.median(int(r["seconds"]) for r in items if r.get("seconds")))
            notes.append(
                f"{key}: median actual/estimate {median:.2f} over {len(ratios)} runs — "
                f"consider raising expected_sec from {est} toward ~{suggested} in catalog.yaml"
            )
        elif median < low_ratio:
            suggested = max(20, int(statistics.median(int(r["seconds"]) for r in items if r.get("seconds"))))
            notes.append(
                f"{key}: median actual/estimate {median:.2f} — "
                f"consider lowering expected_sec from {est} toward ~{suggested}"
            )
    return notes