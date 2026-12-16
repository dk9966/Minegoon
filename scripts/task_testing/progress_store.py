from __future__ import annotations

import json
import sqlite3
import time
from pathlib import Path
from typing import Any

from .history import HISTORY, RESULTS_ROOT, load_history
from .route_tasks import load_task_plans

SCHEMA_VERSION = 1
SQLITE_PATH = RESULTS_ROOT / "progress.sqlite"
COMMITTED_SUMMARY = Path(__file__).resolve().parents[2] / "harness" / "progress-summary.json"

_DDL = """
CREATE TABLE IF NOT EXISTS trips (
    trip_key TEXT PRIMARY KEY,
    schema_version INTEGER NOT NULL,
    recorded_at TEXT NOT NULL,
    pass_id TEXT NOT NULL,
    task_id TEXT NOT NULL,
    step_id TEXT,
    mode TEXT NOT NULL,
    repeat_num INTEGER NOT NULL,
    revision TEXT,
    success INTEGER NOT NULL,
    outcome TEXT,
    seconds INTEGER,
    deaths INTEGER,
    model_calls INTEGER,
    expected_sec REAL,
    first_wrong TEXT,
    top_waster TEXT,
    vision_cost_usd REAL,
    trip_dir TEXT,
    review_json TEXT,
    payload_json TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS trips_pass ON trips(pass_id);
CREATE INDEX IF NOT EXISTS trips_task ON trips(task_id, mode);
CREATE TABLE IF NOT EXISTS moments (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trip_key TEXT NOT NULL,
    kind TEXT,
    waste_score REAL,
    summary TEXT,
    map_path TEXT,
    clip_path TEXT,
    moment_dir TEXT,
    FOREIGN KEY (trip_key) REFERENCES trips(trip_key)
);
CREATE INDEX IF NOT EXISTS moments_trip ON moments(trip_key);
CREATE TABLE IF NOT EXISTS step_timings (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trip_key TEXT NOT NULL,
    step_id TEXT,
    label TEXT,
    duration_sec INTEGER,
    expected_sec REAL,
    ratio REAL,
    slow INTEGER,
    FOREIGN KEY (trip_key) REFERENCES trips(trip_key)
);
"""


def repo_rel(path: Path) -> str:
    root = Path(__file__).resolve().parents[2]
    try:
        return str(path.resolve().relative_to(root))
    except ValueError:
        return str(path)


def trip_key(pass_id: str, task_id: str, mode: str, step_id: str | None, repeat: int) -> str:
    step = step_id or "full"
    return f"{pass_id}:{task_id}:{mode}:{step}:r{repeat}"


def _ensure_sqlite() -> None:
    RESULTS_ROOT.mkdir(parents=True, exist_ok=True)
    with sqlite3.connect(SQLITE_PATH) as connection:
        connection.executescript(_DDL)


def collect_artifacts(out: Path, record: dict) -> dict[str, Any]:
    """Paths relative to repo root for clips, maps, and review.json."""
    stem = f"{record['task']}-r{record['repeat']}"
    folder = out / stem
    review = folder / "review"
    artifacts: dict[str, Any] = {"trip_dir": repo_rel(folder)}
    review_file = folder / "review.json"
    if review_file.exists():
        artifacts["review_json"] = repo_rel(review_file)
    moments: list[dict[str, str]] = []
    if review.is_dir():
        for moment_dir in sorted(review.glob("moment-*")):
            clip = moment_dir / "clip.mp4"
            if not clip.exists():
                clip = moment_dir / "clip.gif"
            entry = {
                "moment_dir": repo_rel(moment_dir),
                "kind": moment_dir.name.split("-", 2)[-1] if moment_dir.name.count("-") >= 2 else "",
            }
            map_path = moment_dir / "map.png"
            if map_path.exists():
                entry["map"] = repo_rel(map_path)
            if clip.exists():
                entry["clip"] = repo_rel(clip)
            summary = moment_dir / "summary.txt"
            if summary.exists():
                entry["summary"] = summary.read_text().strip()
            moments.append(entry)
    if moments:
        artifacts["moments"] = moments
    return artifacts


def build_trip_record(
    *,
    enriched: dict[str, Any],
    out: Path,
    pass_id: str,
) -> dict[str, Any]:
    review = enriched.get("visual_review") or {}
    issues = review.get("issues") or review.get("failures") or []
    review_findings = [
        {
            "kind": (item.get("moment") or {}).get("kind"),
            "waste_score": item.get("waste_score"),
            "summary": item.get("summary"),
        }
        for item in issues
    ]
    time_wasters = review.get("time_wasters") or []
    return {
        "schema": SCHEMA_VERSION,
        "pass_id": pass_id,
        "trip_key": trip_key(
            pass_id,
            enriched["task_id"],
            enriched["mode"],
            enriched.get("step_id"),
            enriched["repeat"],
        ),
        "task_id": enriched["task_id"],
        "step_id": enriched.get("step_id"),
        "mode": enriched["mode"],
        "repeat": enriched["repeat"],
        "revision": enriched.get("iteration_rev"),
        "success": enriched.get("success"),
        "outcome": enriched.get("outcome"),
        "seconds": enriched.get("seconds"),
        "deaths": enriched.get("deaths", 0),
        "model_calls": enriched.get("model_calls", 0),
        "expected_sec": enriched.get("expected_sec") or enriched.get("expected_trip_sec"),
        "first_wrong": enriched.get("first_wrong"),
        "top_waster": enriched.get("top_waster"),
        "vision_cost_usd": review.get("cost_usd", 0),
        "review_findings": review_findings,
        "time_wasters": time_wasters,
        "step_timings": enriched.get("step_timings") or [],
        "hard_cap_sec": enriched.get("hard_cap_sec"),
        "plan_timeout_sec": enriched.get("plan_timeout_sec"),
        "timeout_enforced_sec": enriched.get("timeout_enforced_sec"),
        "plan_exceeds_cap": enriched.get("plan_exceeds_cap"),
        "artifacts": collect_artifacts(out, enriched),
    }


def append_trip(enriched: dict[str, Any], *, out: Path, pass_id: str) -> dict[str, Any]:
    entry = build_trip_record(enriched=enriched, out=out, pass_id=pass_id)
    entry["recorded_at"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    HISTORY.parent.mkdir(parents=True, exist_ok=True)
    with HISTORY.open("a") as handle:
        handle.write(json.dumps(entry, separators=(",", ":")) + "\n")
    _upsert_sqlite(entry)
    return entry


def _upsert_sqlite(entry: dict[str, Any]) -> None:
    _ensure_sqlite()
    key = entry["trip_key"]
    with sqlite3.connect(SQLITE_PATH) as connection:
        connection.execute(
            """
            INSERT OR REPLACE INTO trips (
                trip_key, schema_version, recorded_at, pass_id, task_id, step_id, mode, repeat_num,
                revision, success, outcome, seconds, deaths, model_calls, expected_sec,
                first_wrong, top_waster, vision_cost_usd, trip_dir, review_json, payload_json
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            (
                key,
                entry["schema"],
                entry["recorded_at"],
                entry["pass_id"],
                entry["task_id"],
                entry.get("step_id"),
                entry["mode"],
                entry["repeat"],
                entry.get("revision"),
                1 if entry.get("success") else 0,
                entry.get("outcome"),
                entry.get("seconds"),
                entry.get("deaths", 0),
                entry.get("model_calls", 0),
                entry.get("expected_sec"),
                entry.get("first_wrong"),
                entry.get("top_waster"),
                float(entry.get("vision_cost_usd") or 0),
                (entry.get("artifacts") or {}).get("trip_dir"),
                (entry.get("artifacts") or {}).get("review_json"),
                json.dumps(entry),
            ),
        )
        connection.execute("DELETE FROM moments WHERE trip_key=?", (key,))
        connection.execute("DELETE FROM step_timings WHERE trip_key=?", (key,))
        for moment in (entry.get("artifacts") or {}).get("moments") or []:
            connection.execute(
                """
                INSERT INTO moments(trip_key, kind, waste_score, summary, map_path, clip_path, moment_dir)
                VALUES (?,?,?,?,?,?,?)
                """,
                (
                    key,
                    moment.get("kind"),
                    None,
                    moment.get("summary"),
                    moment.get("map"),
                    moment.get("clip"),
                    moment.get("moment_dir"),
                ),
            )
        for issue in entry.get("review_findings") or []:
            if issue.get("summary"):
                connection.execute(
                    """
                    INSERT INTO moments(trip_key, kind, waste_score, summary, map_path, clip_path, moment_dir)
                    VALUES (?,?,?,?,?,?,?)
                    """,
                    (
                        key,
                        issue.get("kind"),
                        issue.get("waste_score"),
                        issue.get("summary"),
                        None,
                        None,
                        None,
                    ),
                )
        for timing in entry.get("step_timings") or []:
            connection.execute(
                """
                INSERT INTO step_timings(trip_key, step_id, label, duration_sec, expected_sec, ratio, slow)
                VALUES (?,?,?,?,?,?,?)
                """,
                (
                    key,
                    timing.get("step_id"),
                    timing.get("label"),
                    timing.get("duration_sec"),
                    timing.get("expected_sec"),
                    timing.get("ratio"),
                    1 if timing.get("slow") else 0,
                ),
            )
        connection.commit()


def rebuild_sqlite_from_jsonl() -> int:
    """Re-import JSONL into SQLite (repair or bootstrap)."""
    _ensure_sqlite()
    rows = load_history()
    with sqlite3.connect(SQLITE_PATH) as connection:
        connection.execute("DELETE FROM moments")
        connection.execute("DELETE FROM step_timings")
        connection.execute("DELETE FROM trips")
        connection.commit()
    for row in rows:
        if row.get("trip_key"):
            _upsert_sqlite(row)
        else:
            # Legacy row: minimal upgrade
            legacy = {
                "schema": SCHEMA_VERSION,
                "trip_key": trip_key(
                    str(row.get("pass_id")),
                    str(row.get("task_id")),
                    str(row.get("mode", "full")),
                    row.get("step_id"),
                    int(row.get("repeat", 1)),
                ),
                "recorded_at": row.get("recorded_at", ""),
                **row,
                "review_findings": [],
                "time_wasters": [],
                "step_timings": [],
                "artifacts": {},
            }
            _upsert_sqlite(legacy)
    return len(rows)


def write_committed_summary() -> Path:
    _profiles, plans = load_task_plans()
    del _profiles
    rows = load_history()
    by_task: dict[str, dict[str, Any]] = {}
    by_step: dict[str, dict[str, Any]] = {}
    failures: dict[str, int] = {}
    for row in rows:
        task_id = str(row.get("task_id"))
        if row.get("mode") == "step" and row.get("step_id"):
            step_key = f"{task_id}:{row.get('step_id')}"
            bucket = by_step.setdefault(step_key, {"runs": 0, "passes": 0, "seconds": []})
        elif row.get("mode") == "full":
            bucket = by_task.setdefault(task_id, {"runs": 0, "passes": 0, "seconds": []})
        else:
            continue
        bucket["runs"] += 1
        if row.get("success"):
            bucket["passes"] += 1
        if row.get("seconds") is not None:
            bucket["seconds"].append(int(row["seconds"]))
        bucket["last_pass_id"] = row.get("pass_id")
        if not row.get("success"):
            sig = str(row.get("first_wrong") or row.get("top_waster") or row.get("outcome") or "unknown")
            label = f"{task_id}:{row.get('step_id')}" if row.get("mode") == "step" else task_id
            failures[f"{label}|{sig[:160]}"] = failures.get(f"{label}|{sig[:160]}", 0) + 1

    def rollup(buckets: dict[str, dict]) -> dict[str, Any]:
        out = {}
        for key, bucket in sorted(buckets.items()):
            times = bucket["seconds"]
            task_id = key.split(":", 1)[0] if ":" in key else key
            plan = plans.get(task_id)
            entry: dict[str, Any] = {
                "runs": bucket["runs"],
                "passes": bucket["passes"],
                "pass_rate": round(bucket["passes"] / bucket["runs"], 3) if bucket["runs"] else 0,
                "median_seconds": int(sorted(times)[len(times) // 2]) if times else None,
                "last_pass_id": bucket.get("last_pass_id"),
            }
            if plan and plan.group:
                entry["group"] = plan.group
            out[key] = entry
        return out

    tasks_out = rollup(by_task)
    steps_out = rollup(by_step)
    catalog_groups: dict[str, list[str]] = {}
    for task_id, plan in sorted(plans.items()):
        if plan.group:
            catalog_groups.setdefault(plan.group, []).append(task_id)
    recurring = sorted(
        (
            {"task_id": key.split("|", 1)[0], "signature": key.split("|", 1)[1], "count": count}
            for key, count in failures.items()
        ),
        key=lambda item: -item["count"],
    )[:20]

    summary = {
        "schema": SCHEMA_VERSION,
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "total_trips": len(rows),
        "tasks_full": tasks_out,
        "steps": steps_out,
        "tasks": tasks_out,
        "catalog_groups": catalog_groups,
        "recurring_failures": recurring,
    }
    COMMITTED_SUMMARY.parent.mkdir(parents=True, exist_ok=True)
    COMMITTED_SUMMARY.write_text(json.dumps(summary, indent=2) + "\n")
    return COMMITTED_SUMMARY


def export_dashboard(path: Path | None = None) -> Path:
    """Single JSON bundle for an external progress dashboard."""
    path = path or RESULTS_ROOT / "progress-export.json"
    if SQLITE_PATH.exists():
        _ensure_sqlite()
    else:
        rebuild_sqlite_from_jsonl()
    rows = load_history()
    summary_path = write_committed_summary()
    payload = {
        "schema": SCHEMA_VERSION,
        "exported_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "summary": json.loads(summary_path.read_text()),
        "trips": rows,
        "paths": {
            "history_jsonl": repo_rel(HISTORY),
            "progress_sqlite": repo_rel(SQLITE_PATH),
        },
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n")
    return path