from __future__ import annotations

import json
import statistics
import time
from collections import defaultdict
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
FIX_LOOP_DOC = ROOT / "docs" / "08-task-test-fix-loop.md"
RESULTS = Path(__file__).resolve().parents[1] / "results" / "task-tests"


def _pass_dir(pass_id: str) -> Path:
    return RESULTS / f"pass-{pass_id}"


def pass_rates_markdown(records: list[dict]) -> str:
    buckets: dict[str, list[dict]] = defaultdict(list)
    for row in records:
        key = f"{row.get('task_id')}:{row.get('step_id') or '?'}"
        buckets[key].append(row)
    lines = [
        "| Task:step | Pass | Avg s | Est s | Avg/Est | Cap s | Outcomes |",
        "|---|---:|---:|---:|---:|---:|---|",
    ]
    for key in sorted(buckets):
        rows = buckets[key]
        passed = sum(1 for row in rows if row.get("success"))
        times = [int(row.get("seconds") or 0) for row in rows]
        avg = statistics.mean(times) if times else 0
        est = rows[0].get("expected_sec") or rows[0].get("estimated_sec")
        cap = rows[0].get("timeout_enforced_sec") or rows[0].get("hard_cap_sec")
        ratios = [row.get("duration_vs_estimate") for row in rows if row.get("duration_vs_estimate")]
        ratio_cell = f"{statistics.mean(ratios):.2f}" if ratios else "-"
        outcomes = ", ".join(sorted({str(row.get("outcome") or "?") for row in rows}))
        lines.append(
            f"| {key} | {passed}/{len(rows)} | {avg:.0f} | {est or '-'} | {ratio_cell} | {cap or '-'} | {outcomes} |"
        )
    return "\n".join(lines)


def diagnosed_problems(pass_dir: Path, records: list[dict]) -> list[dict]:
    problems: list[dict] = []
    judge_file = pass_dir / "premium-judge" / "judgments.json"
    if judge_file.exists():
        for row in json.loads(judge_file.read_text()):
            premium = row.get("premium") or {}
            problems.append(
                {
                    "trip": row.get("trip_key"),
                    "root_cause": premium.get("root_cause"),
                    "research_notes": premium.get("research_notes"),
                    "sources": premium.get("sources") or [],
                    "fix_proposal": premium.get("fix_proposal"),
                    "quality_pass": premium.get("quality_pass"),
                    "cheap_summary": row.get("cheap_summary"),
                    "evidence": f"`{pass_dir.name}/premium-judge/judgments.json`",
                }
            )
    for row in records:
        if row.get("outcome") == "bad_setup":
            problems.append(
                {
                    "trip": f"{row.get('task_id')}:{row.get('step_id')} r{row.get('repeat')}",
                    "root_cause": "bad_setup",
                    "fix_proposal": row.get("reason"),
                    "quality_pass": False,
                    "cheap_summary": "-",
                    "evidence": "harness trip-setup",
                }
            )
    return problems


def render_pass_section(
    *,
    pass_id: str,
    revision: str,
    records: list[dict],
    pass_dir: Path,
    changes_applied: str,
    run_result: str,
    runner: str,
) -> str:
    problems = diagnosed_problems(pass_dir, records)
    vision = sum((row.get("visual_review") or {}).get("cost_usd", 0) for row in records)
    premium = sum(float(row.get("premium_judge_cost_usd") or 0) for row in records)
    timestamp = time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime())
    lines = [
        f"## Pass {pass_id}",
        "",
        f"- **When:** {timestamp}",
        f"- **Revision:** `{revision}`",
        f"- **Runner:** {runner or 'local'}",
        f"- **Trips:** {len(records)} | **Vision:** ${vision:.4f} | **Premium judge:** ${premium:.4f}",
        f"- **Result:** {run_result}",
        "",
        "### Pass rates (per step)",
        "",
        pass_rates_markdown(records) if records else "_No trips._",
        "",
        "### Diagnosed problems",
        "",
    ]
    if not problems:
        lines.append("_None flagged this pass (or premium judge off)._")
    else:
        for index, problem in enumerate(problems, start=1):
            lines.append(f"{index}. **{problem.get('trip')}** — {problem.get('root_cause')}")
            if problem.get("research_notes"):
                lines.append(f"   - Research: {problem.get('research_notes')}")
            for src in problem.get("sources") or []:
                lines.append(f"   - Source: {src}")
            lines.append(f"   - Cheap layer: {problem.get('cheap_summary')}")
            lines.append(f"   - Proposed fix: {problem.get('fix_proposal')}")
            lines.append(f"   - Evidence: {problem.get('evidence')}")
            lines.append("")
    lines.extend(["### Fixes applied this pass", "", changes_applied.strip() or "_No code/plan changes in this commit yet._", ""])
    summary_md = pass_dir / "premium-judge" / "summary.md"
    if summary_md.exists():
        lines.extend(["### Premium judge summary", "", summary_md.read_text().strip(), ""])
    return "\n".join(lines)


def ensure_fix_loop_doc() -> None:
    if FIX_LOOP_DOC.exists():
        return
    FIX_LOOP_DOC.write_text(
        """# Task test fix loop

Autonomous loop: **short step tests** (hard caps, no full Ender Dragon E2E) → cheap vision/detectors →
**premium judge** (research-first, condensed evidence, budget cap) → **this log** → code/plan/harness fixes → retest.

Judge and fixer: **research before deciding** (wiki, speedrun strats, reference bots); cite in diagnosis.
See `harness/task-plans/FIX-LOOP-AGENT.md`. Owner rules are guidance — no babysitting.

Runs belong on **agents-1** when reachable (`infra/agents/run-task-pass.sh`). Each section below is one pass.

"""
    )


def append_pass_documentation(
    *,
    pass_id: str,
    revision: str,
    records: list[dict],
    changes_applied: str = "",
    run_result: str = "completed",
    runner: str = "",
) -> Path:
    ensure_fix_loop_doc()
    pass_dir = _pass_dir(pass_id)
    section = render_pass_section(
        pass_id=pass_id,
        revision=revision,
        records=records,
        pass_dir=pass_dir,
        changes_applied=changes_applied,
        run_result=run_result,
        runner=runner,
    )
    snippet = pass_dir / "fix-loop-section.md"
    snippet.write_text(section + "\n")
    text = FIX_LOOP_DOC.read_text()
    if f"## Pass {pass_id}" in text:
        prefix, _, suffix = text.partition(f"## Pass {pass_id}")
        if suffix:
            next_heading = suffix.find("\n## Pass ")
            old_tail = suffix[next_heading:] if next_heading >= 0 else ""
            text = prefix.rstrip() + "\n\n" + section + "\n" + old_tail.lstrip()
        else:
            text = prefix.rstrip() + "\n\n" + section + "\n"
    else:
        text = text.rstrip() + "\n\n" + section + "\n"
    FIX_LOOP_DOC.write_text(text)
    return FIX_LOOP_DOC


def load_records(pass_id: str) -> list[dict]:
    path = _pass_dir(pass_id) / "records.json"
    if not path.exists():
        return []
    return json.loads(path.read_text())