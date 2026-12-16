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

    lines = [f"# Task test pass {pass_id}", ""]
    lines.extend([
        "## Per step (default runs)",
        "",
        "| Task | Step | Activity | Pass | Avg s | Est s | Avg/Est | Cap s | Slow |",
        "|---|---|---|---:|---:|---:|---:|---:|---:|",
    ])
    for (task_id, step_id) in sorted(step_rows):
        if step_id == "__full__":
            continue
        rows = step_rows[(task_id, step_id)]
        passed = sum(1 for row in rows if row.get("success"))
        times = [row["seconds"] for row in rows]
        expected = rows[0].get("expected_sec") or rows[0].get("estimated_sec")
        activity = rows[0].get("activity") or "-"
        cap = rows[0].get("timeout_enforced_sec") or rows[0].get("hard_cap_sec")
        ratios = [row.get("duration_vs_estimate") for row in rows if row.get("duration_vs_estimate")]
        avg_ratio = statistics.mean(ratios) if ratios else None
        slow = sum(1 for row in rows if row.get("step_slow"))
        ratio_cell = f"{avg_ratio:.2f}" if avg_ratio is not None else "-"
        lines.append(
            f"| {task_id} | {step_id} | {activity} | {passed}/{len(rows)} | {statistics.mean(times):.0f} | "
            f"{expected or '-'} | {ratio_cell} | {cap or '-'} | {slow}/{len(rows)} |"
        )

    lines.extend(["", "## Per task (full E2E — reserved)", "", "| Task | Pass | Avg s | Expected | First wrong (worst trip) | Top time-waster |", "|---|---:|---:|---:|---|---|"])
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

    token_cost = sum((row.get("visual_review") or {}).get("cost_usd", 0) for row in records)
    premium_cost = sum(float(row.get("premium_judge_cost_usd") or 0) for row in records)
    wall = sum(row.get("seconds", 0) for row in records)
    lines.extend([
        "",
        f"Wall time (sum of trip seconds): {wall}s",
        f"Vision spend this pass: ${token_cost:.4f}",
        f"Premium judge spend: ${premium_cost:.4f} (see premium-judge/summary.md)",
    ])
    summary_md = out / "premium-judge" / "summary.md"
    if summary_md.exists():
        lines.extend(["", "## Premium judge", "", summary_md.read_text().strip()])
    (out / "report.md").write_text("\n".join(lines) + "\n")
    (out / "records.json").write_text(json.dumps(records, indent=2) + "\n")


def write_history_dashboard(path: Path | None = None) -> None:
    path = path or Path(__file__).resolve().parents[1] / "results" / "task-tests" / "dashboard.md"
    rows = load_history()
    if not rows:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("# Task test history\n\nNo runs yet.\n")
        return
    by_step: dict[str, list[dict]] = defaultdict(list)
    for row in rows:
        if row.get("mode") == "step" and row.get("step_id"):
            by_step[f"{row['task_id']}:{row['step_id']}"].append(row)
    lines = ["# Task test history (plan steps)", "", "| Task:step | Runs | Pass rate | Median s | Last pass | Trend |", "|---|---:|---:|---:|---|---|"]
    for key in sorted(by_step):
        items = by_step[key]
        passes = sum(1 for item in items if item.get("success"))
        times = [item["seconds"] for item in items]
        med = statistics.median(times)
        last = items[-1]
        trend = "up" if last.get("success") else "fail"
        lines.append(
            f"| {key} | {len(items)} | {passes}/{len(items)} | {med:.0f} | {last.get('pass_id')} | {trend} |"
        )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines) + "\n")