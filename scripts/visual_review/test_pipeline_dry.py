#!/usr/bin/env python3
"""Dry-run visual review pipeline without Docker or RCON."""

from __future__ import annotations

import json
import shutil
import tempfile
from pathlib import Path
from subprocess import CompletedProcess

import sys

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from visual_review.config import ReviewConfig
from visual_review.pipeline import TripRecorder, finish_trip

FIXTURE = Path(__file__).resolve().parent / "fixtures" / "minimal_snapshot.json"


def main() -> None:
    config = ReviewConfig(
        enabled=True,
        snapshots_only=True,
        model="",
        frame_seconds=1,
        clip_seconds=4,
        sample_seconds=30,
        max_moments=10,
        max_vision_moments=2,
    )
    with tempfile.TemporaryDirectory() as tmp:
        data_dir = Path(tmp) / "lane"
        lane = "run_a"
        snap_dir = data_dir / "plugins" / "Minegoon" / lane
        snap_dir.mkdir(parents=True)

        def rcon(*_args) -> CompletedProcess[str]:
            shutil.copy(FIXTURE, snap_dir / "harness-snapshot.json")
            return CompletedProcess(args=(), returncode=0, stdout="ok\n", stderr="")

        def state_dir(root: Path, name: str) -> Path:
            return root / "plugins" / "Minegoon" / name

        def poll_sample(_helper: str, started: float) -> dict:
            return {"block": (10, 64, -20), "health": 12, "food": 20, "tps": "20.0"}

        recorder = TripRecorder(
            lane, data_dir, "Builder-A", config, "stone", 8, rcon, state_dir, poll_sample, poll_inventory=None
        )
        recorder.timeline = [
            {"at": 0, "block": (10, 64, -20), "health": 20},
            {"at": 30, "block": (10, 64, -20), "health": 18},
            {"at": 60, "block": (10, 64, -20), "health": 14, "have_stone": 2},
            {"at": 90, "block": (10, 64, -20), "health": 8, "have_stone": 2},
        ]
        recorder.frames = []
        trip_dir = Path(tmp) / "trip"
        trip_dir.mkdir()
        record = {
            "task": "stone",
            "outcome": "timeout",
            "reason": "gave up",
            "deaths": 0,
            "stood_still": "stood on one block for about 120s",
        }
        events = [{"at": 45, "kind": "failed", "detail": "could not reach ore"}]
        review = finish_trip(recorder, trip_dir=trip_dir, record=record, events_with_time=events, data_dir=data_dir)
        assert review["issues"], review
        maps = list((trip_dir / "review").glob("moment-*/map.png"))
        assert maps, "expected at least one moment map"
        assert (trip_dir / "review.json").exists()
        print("dry pipeline ok", len(review["failures"]), "moments")


if __name__ == "__main__":
    main()