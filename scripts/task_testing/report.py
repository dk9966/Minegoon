from __future__ import annotations

import json
import statistics
from collections import defaultdict
from pathlib import Path
from typing import Any

from .analyze import first_wrong, top_waster
from .history import load_history


def write_pass_report(
    out: Path,
    *,
    pass_id: str,
    records: list[dict],
) -> None:
    task_rows: dict[str, list[dict]] = defaultdict(list)
    step_rows: dict[tuple[str, str], list[dict]] = defaultdict(list)
    for record in records:
        task_rows[record["task_id"]].append(record)
        key = (record["task_id"], record.get("step_id") or "__full__")
        step_rows[key].append(record)

    lines = [
        f"# Task test pass {pass_id}",
        "",
        "## Per task (full runs)",
        "",
        "| Task | Pass | Avg s | Expected | First wrong (worst trip) | Top time-waster |",
        "|---|---:|---:|---:|---|---|",
    ]
    for task_id in sorted(task_rows):
        rows = [row for row in task_rows[task_id] if row.get("mode") == "full"]
        if not rows:
            continue
        passed = sum(1 for row in rows if row.get("success"))
        times = [row["seconds"] for row in rows]
        expected = rows[0].get("expected_trip_sec")
        worst = max(rows, key=lambda row: row.get("seconds", 0))
        lines.append(
            f"| {task_id} | {passed}/{len(rows)} | {statistics.mean(times):.0f} | "
            f"{expected or '-'} | {first_wrong(worst) or '-'} | {top_waster(worst) or '-'} |"
        )

    lines.extend(["", "## Per step", "", "| Task | Step | Pass | Avg s | Expected | Slow (>3×) |", "|---|---|---:|---:|---:|---:|"])
    for (task_id, step_id) in sorted(step_rows):
        if step_id == "__full__":
            continue
        rows = step_rows[(task_id, step_id)]
        passed = sum(1 for row in rows if row.get("success"))
        times = [row["seconds"] for row in rows]
        expected = rows[0].get("expected_sec")
        slow = sum(1 for row in rows if row.get("step_slow"))
        lines.append(
            f"| {task_id} | {step_id} | {passed}/{len(rows)} | {statistics.mean(times):.0f} | "
            f"{expected or '-'} | {slow}/{len(rows)} |"
        )

    token_cost = sum((row.get("visual_review") or {}).get("cost_usd", 0) for row in records)
    wall = sum(row.get("seconds", 0) for row in records)
    lines.extend([
        "",
        f"Wall time (sum of trip seconds): {wall}s",
        f"Vision spend this pass: ${token_cost:.4f}",
    ])
    (out / "report.md").write_text("\n".join(lines) + "\n")
    (out / "records.json").write_text(json.dumps(records, indent=2) + "\n")


def write_history_dashboard(path: Path | None = None) -> None:
    path = path or Path(__file__).resolve().parents[1] / "results" / "task-tests" / "dashboard.md"
    rows = load_history()
    if not rows:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("# Task test history\n\nNo runs yet.\n")
        return
    by_task: dict[str, list[dict]] = defaultdict(list)
    for row in rows:
        if row.get("mode") == "full":
            by_task[row["task_id"]].append(row)
    lines = ["# Task test history", "", "| Task | Runs | Pass rate | Median s | Last pass | Trend |", "|---|---:|---:|---:|---|---|"]
    for task_id in sorted(by_task):
        items = by_task[task_id]
        passes = sum(1 for item in items if item.get("success"))
        times = [item["seconds"] for item in items]
        med = statistics.median(times)
        last = items[-1]
        trend = "up" if last.get("success") else "fail"
        lines.append(
            f"| {task_id} | {len(items)} | {passes}/{len(items)} | {med:.0f} | {last.get('pass_id')} | {trend} |"
        )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines) + "\n")