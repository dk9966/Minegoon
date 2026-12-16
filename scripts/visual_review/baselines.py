from __future__ import annotations

import json
import statistics
from pathlib import Path

_MAX_SAMPLES = 40
_SLOW_RATIO = 3.0


def _path(root: Path) -> Path:
    return root / "visual-review-baselines.json"


def load(root: Path) -> dict:
    path = _path(root)
    if not path.exists():
        return {}
    return json.loads(path.read_text())


def save(root: Path, data: dict) -> None:
    path = _path(root)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n")


def step_key(task: str, step: str) -> str:
    return f"{task}::{step.strip().lower()}"


def median_seconds(root: Path, task: str, step: str) -> float | None:
    data = load(root)
    bucket = data.get(step_key(task, step))
    if not bucket or not bucket.get("seconds"):
        return None
    return float(statistics.median(bucket["seconds"]))


def trip_median_seconds(root: Path, task: str) -> float | None:
    data = load(root)
    prefix = f"{task}::"
    trip_key = f"{task}::__trip__"
    if trip_key in data and data[trip_key].get("seconds"):
        return float(statistics.median(data[trip_key]["seconds"]))
    all_seconds = []
    for key, bucket in data.items():
        if key.startswith(prefix) and not key.endswith("::__trip__"):
            all_seconds.extend(bucket.get("seconds", []))
    if len(all_seconds) < 3:
        return None
    return float(statistics.median(all_seconds))


def record(root: Path, task: str, step: str, seconds: float) -> None:
    if seconds <= 0 or seconds > 3600:
        return
    data = load(root)
    key = step_key(task, step)
    bucket = data.setdefault(key, {"seconds": []})
    bucket["seconds"] = (bucket["seconds"] + [round(seconds, 1)])[-_MAX_SAMPLES:]
    save(root, data)


def record_trip(root: Path, task: str, seconds: float) -> None:
    if seconds <= 0:
        return
    data = load(root)
    key = f"{task}::__trip__"
    bucket = data.setdefault(key, {"seconds": []})
    bucket["seconds"] = (bucket["seconds"] + [round(seconds, 1)])[-_MAX_SAMPLES:]
    save(root, data)


def slow_step(root: Path, task: str, step: str, seconds: float) -> tuple[bool, float, float | None]:
    """Returns (is_slow, ratio, baseline_median)."""
    baseline = median_seconds(root, task, step)
    if baseline is None or baseline < 5:
        return False, 1.0, baseline
    ratio = seconds / baseline
    return ratio >= _SLOW_RATIO, ratio, baseline