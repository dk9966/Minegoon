from __future__ import annotations

import sqlite3
import time
from pathlib import Path
from typing import Any

from .history import RESULTS_ROOT

HARNESS_DB = RESULTS_ROOT / "failure-memory.sqlite"

_SCHEMA = """
CREATE TABLE IF NOT EXISTS failure_index (
    id INTEGER PRIMARY KEY,
    action_key TEXT NOT NULL,
    situation TEXT NOT NULL,
    cause_class TEXT NOT NULL,
    lesson TEXT NOT NULL DEFAULT '',
    count INTEGER NOT NULL DEFAULT 1,
    last_at INTEGER NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS failure_index_key ON failure_index(action_key, situation, cause_class);
"""


def ensure_harness_db() -> Path:
    HARNESS_DB.parent.mkdir(parents=True, exist_ok=True)
    with sqlite3.connect(HARNESS_DB) as connection:
        connection.executescript(_SCHEMA)
    return HARNESS_DB


def _upsert(
    connection: sqlite3.Connection,
    *,
    action_key: str,
    situation: str,
    cause_class: str,
    lesson: str,
) -> None:
    now = int(time.time() * 1000)
    connection.execute(
        """
        INSERT INTO failure_index(action_key, situation, cause_class, lesson, count, last_at)
        VALUES(?, ?, ?, ?, 1, ?)
        ON CONFLICT(action_key, situation, cause_class) DO UPDATE SET
          count=count+1,
          lesson=CASE WHEN excluded.lesson != '' THEN excluded.lesson ELSE lesson END,
          last_at=excluded.last_at
        """,
        (action_key[:120], situation[:120], cause_class[:80], (lesson or "")[:500], now),
    )


def record_from_trip(record: dict[str, Any], *, task_id: str, step_id: str | None) -> None:
    """Learn from harness outcomes into the cross-pass failure index."""
    if record.get("success") and not record.get("top_waster"):
        return
    ensure_harness_db()
    action = f"task:{task_id}" if not step_id else f"step:{task_id}:{step_id}"
    situation = f"{task_id} {record.get('item', '')} {record.get('mode', 'full')}".strip()
    review = record.get("visual_review") or {}
    issues = review.get("issues") or review.get("failures") or []
    cause = str(record.get("outcome") or "failed")
    if issues:
        top = max(issues, key=lambda row: float(row.get("waste_score", 0)))
        moment = top.get("moment") or {}
        cause = str(moment.get("kind") or cause)
    elif record.get("stood_still"):
        cause = "stood_still"
    lesson = str(record.get("top_waster") or record.get("first_wrong") or record.get("reason") or "")
    if not lesson:
        return
    with sqlite3.connect(HARNESS_DB) as connection:
        _upsert(connection, action_key=action, situation=situation, cause_class=cause, lesson=lesson)
        connection.commit()


def merge_harness_into_lane(lane_plugin_dir: Path) -> None:
    """Copy accumulated harness failures into a lane's minegoon.db (helper memory)."""
    if not HARNESS_DB.exists():
        ensure_harness_db()
    lane_plugin_dir.mkdir(parents=True, exist_ok=True)
    lane_db = lane_plugin_dir / "minegoon.db"
    with sqlite3.connect(lane_db) as connection:
        connection.executescript(_SCHEMA)
        connection.execute("ATTACH DATABASE ? AS harness", (str(HARNESS_DB),))
        connection.execute("""
            INSERT INTO failure_index(action_key, situation, cause_class, lesson, count, last_at)
            SELECT action_key, situation, cause_class, lesson, count, last_at FROM harness.failure_index WHERE true
            ON CONFLICT(action_key, situation, cause_class) DO UPDATE SET
              count=MAX(failure_index.count, excluded.count),
              lesson=CASE WHEN excluded.lesson != '' THEN excluded.lesson ELSE failure_index.lesson END,
              last_at=MAX(failure_index.last_at, excluded.last_at)
        """)
        connection.commit()


def export_counts() -> int:
    if not HARNESS_DB.exists():
        return 0
    with sqlite3.connect(HARNESS_DB) as connection:
        row = connection.execute("SELECT COUNT(*) FROM failure_index").fetchone()
    return int(row[0]) if row else 0