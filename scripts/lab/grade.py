"""Grades a run folder: a verdict per trip, pages for its flagged moments, the judge's reading, and a report.

The report scores each sector on its own, so a gain in one cannot hide a loss
in another: the pass rate with its Wilson range, how far failed trips got,
time and model cost on passing trips, and how many trips broke a process
limit. Trips the harness could not run, and trips on a lagging server, count
against the setup and are left out of the pass rate.
"""

from __future__ import annotations

import json
import math
import statistics
from collections import Counter, defaultdict
from pathlib import Path

from lab import critic, pages, trace
from lab.judge import Judge

Z = 1.96


def records(run: Path) -> list[dict]:
    """Every trip record in a run folder, skipping the folder's own outputs."""
    out = []
    for path in sorted(run.glob("*.json")):
        data = json.loads(path.read_text())
        if isinstance(data, dict) and "scenario" in data and "status" in data:
            out.append(data)
    return out


def grade(run: Path, judge: Judge | None = None, limits: dict | None = None) -> list[dict]:
    limits = critic.load_limits() if limits is None else limits
    verdicts = []
    for record in records(run):
        if record["status"] in ("skipped", "harness"):
            verdicts.append(left_out(record))
            continue
        trace_file = run / record.get("trace", "")
        trip = trace.load(trace_file) if record.get("trace") and trace_file.exists() else None
        verdict = critic.judge_trip(record, trip, limits)
        entry = verdict.as_dict() | summary_of(record) | {"model_cost": verdict.metrics.get("model_cost")}
        if trip and verdict.moments:
            pages.write(trip, record, verdict.moments, run / "pages")
            if judge and judge.enabled:
                texts = [(run / "pages" / f"{record['id']}-m{number}.txt").read_text()
                         for number in range(1, len(entry["moments"]) + 1)]
                for moment, answers in zip(entry["moments"], judge.read_all(texts)):
                    moment["judge"] = answers
        verdicts.append(entry)
    (run / "verdicts.json").write_text(json.dumps(verdicts, indent=1) + "\n")
    (run / "report.md").write_text(report(run.name, verdicts, judge))
    return verdicts


def summary_of(record: dict) -> dict:
    return {key: record.get(key) for key in ("scenario", "sector", "grade", "seed", "status", "reason", "stage",
                                            "seconds", "outcome")}


def left_out(record: dict) -> dict:
    return summary_of(record) | {"id": record["id"], "passed": False, "setup_ok": False, "gates": {},
                                 "metrics": {}, "over": {}, "failing": {}, "moments": []}


def wilson(passed: int, total: int, z: float = Z) -> tuple[float, float]:
    """The Wilson score range for a pass rate: honest for a handful of trips, unlike plus or minus."""
    if total == 0:
        return 0.0, 1.0
    rate = passed / total
    middle = rate + z * z / (2 * total)
    spread = z * math.sqrt(rate * (1 - rate) / total + z * z / (4 * total * total))
    scale = 1 + z * z / total
    return round(max(0.0, (middle - spread) / scale), 3), round(min(1.0, (middle + spread) / scale), 3)


def sectors(verdicts: list[dict]) -> dict[str, dict]:
    grouped: dict[str, list[dict]] = defaultdict(list)
    for verdict in verdicts:
        grouped[verdict.get("sector") or "?"].append(verdict)
    out = {}
    for sector, trips in sorted(grouped.items()):
        counted = [trip for trip in trips if trip["setup_ok"]]
        passed = [trip for trip in counted if trip["passed"]]
        failed = [trip for trip in counted if not trip["passed"]]
        out[sector] = {
            "trips": len(trips),
            "counted": len(counted),
            "passed": len(passed),
            "rate": round(len(passed) / len(counted), 3) if counted else None,
            "range": wilson(len(passed), len(counted)),
            "failed_stage": round(statistics.mean(trip.get("stage") or 0 for trip in failed) / 4, 2) if failed else None,
            "seconds": median(trip.get("seconds") for trip in passed),
            "cost": median(trip.get("model_cost") for trip in passed),
            "over_limits": sum(1 for trip in counted if trip["failing"]),
        }
    return out


def median(values) -> float | None:
    present = [value for value in values if value is not None]
    return round(statistics.median(present), 3) if present else None


def report(name: str, verdicts: list[dict], judge: Judge | None) -> str:
    lines = [f"# Run {name}", "",
             "| sector | passed | rate (95% range) | failed got | median s | median cost | over limits | left out |",
             "|---|---|---|---|---|---|---|---|"]
    for sector, score in sectors(verdicts).items():
        rate = "-" if score["rate"] is None else f"{score['rate']:.2f} ({score['range'][0]:.2f}-{score['range'][1]:.2f})"
        lines.append(f"| {sector} | {score['passed']}/{score['counted']} | {rate} | "
                     f"{dash(score['failed_stage'])} | {dash(score['seconds'])} | {dash(score['cost'])} | "
                     f"{score['over_limits']} | {score['trips'] - score['counted']} |")
    lines += ["", "## Trips", ""]
    for verdict in verdicts:
        failed = [gate for gate, ok in verdict["gates"].items() if not ok]
        state = "pass" if verdict["passed"] else "left out" if not verdict["setup_ok"] else "fail"
        lines.append(f"- **{verdict['id']}**: {state}, {verdict.get('status')}"
                     + (f", gates failed: {', '.join(failed)}" if failed else "")
                     + (f", over: {'; '.join(f'{k} {v}' + ('' if k in verdict['failing'] else ' (hand-set, flags only)') for k, v in verdict['over'].items())}" if verdict["over"] else "")
                     + (f", reason: {verdict['reason']}" if verdict.get("reason") else ""))
        for number, moment in enumerate(verdict["moments"], 1):
            judged = moment.get("judge")
            said = (f" judge: {judged['pattern']['pattern']} / {judged['part']['part']}: "
                    f"{judged['mistake']['mistake']} Instead, {judged['mistake'].get('remedy', 'none')}: "
                    f"{judged['mistake'].get('instead', '')}" if judged else "")
            lines.append(f"  - m{number} {moment['kind']} at {moment['center']}: {moment['detail'][:160]}.{said}")
    groups: dict[str, Counter] = defaultdict(Counter)
    for verdict in verdicts:
        for judged in filter(None, (moment.get("judge") for moment in verdict["moments"])):
            groups[judged["pattern"]["pattern"]][judged["mistake"].get("remedy", "none")] += 1
    if groups:
        lines += ["", "## Failure groups, largest first, with the remedies the judge named", ""]
        lines += [f"- {pattern}: {sum(remedies.values())}; "
                  + ", ".join(f"{remedy} {count}" for remedy, count in remedies.most_common())
                  for pattern, remedies in sorted(groups.items(), key=lambda item: -sum(item[1].values()))]
    if judge and judge.calls:
        lines += ["", f"Judge: {judge.calls} calls to {judge.model}, ${judge.spent:.4f}."]
    return "\n".join(lines) + "\n"


def dash(value) -> str:
    return "-" if value is None else str(value)
