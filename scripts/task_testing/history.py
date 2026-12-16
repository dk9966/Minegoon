from __future__ import annotations

import json
import time
from pathlib import Path
from typing import Any

RESULTS_ROOT = Path(__file__).resolve().parents[1] / "results" / "task-tests"
HISTORY = RESULTS_ROOT / "history.jsonl"


def pass_dir(pass_id: str) -> Path:
    folder = RESULTS_ROOT / f"pass-{pass_id}"
    folder.mkdir(parents=True, exist_ok=True)
    return folder


def append_entry(entry: dict[str, Any]) -> None:
    HISTORY.parent.mkdir(parents=True, exist_ok=True)
    entry = {"recorded_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), **entry}
    with HISTORY.open("a") as handle:
        handle.write(json.dumps(entry, separators=(",", ":")) + "\n")


def load_history() -> list[dict]:
    if not HISTORY.exists():
        return []
    rows = []
    for line in HISTORY.read_text().splitlines():
        if line.strip():
            rows.append(json.loads(line))
    return rows