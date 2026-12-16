from __future__ import annotations

import json
import shutil
import time
from dataclasses import dataclass, field
from pathlib import Path

from .config import ReviewConfig
from .moments import Moment, detect
from .render import load_snapshot, render_map, snapshot_text, write_clip
from .vision import openrouter_settings, review_failure

_SNAPSHOT_NAME = "harness-snapshot.json"


@dataclass
class TripRecorder:
    lane_name: str
    data_dir: Path
    helper: str
    config: ReviewConfig
    goal_item: str
    goal_count: int
    rcon: object
    state_dir: object
    poll_sample: object
    poll_inventory: object | None = None
    started: float = field(default_factory=time.time)
    timeline: list[dict] = field(default_factory=list)
    frames: list[dict] = field(default_factory=list)
    next_frame: float = 0.0
    next_snapshot: float = 0.0
    review_dir: Path | None = None

    def tick(self, now: float | None = None) -> None:
        if not self.config.enabled:
            return
        clock = now or time.time()
        if clock < self.next_frame:
            return
        point = self._poll(clock)
        self.timeline.append(point)
        self.next_frame = clock + self.config.frame_seconds
        if self.review_dir and clock >= self.next_snapshot:
            self._capture_frame(clock, point)
            self.next_snapshot = clock + 10

    def _poll(self, clock: float) -> dict:
        point = self.poll_sample(self.helper, self.started)
        point["at"] = round(clock - self.started)
        if self.goal_item and self.poll_inventory:
            held = self.poll_inventory(self.helper)
            point[f"have_{self.goal_item}"] = held.get(self.goal_item, 0)
            point["have"] = held.get(self.goal_item, 0)
        return point

    def _capture_frame(self, clock: float, point: dict) -> None:
        assert self.review_dir is not None
        self._pull_snapshot()
        source = self.state_dir(self.data_dir, self.lane_name) / _SNAPSHOT_NAME
        if not source.exists():
            return
        index = len(self.frames)
        frame_dir = self.review_dir / "frames"
        frame_dir.mkdir(parents=True, exist_ok=True)
        snap_copy = frame_dir / f"{index:04d}.json"
        shutil.copy(source, snap_copy)
        data = load_snapshot(snap_copy)
        path = [(p["block"][0], p["block"][2]) for p in self.timeline if p.get("block")][-30:]
        png = frame_dir / f"{index:04d}.png"
        render_map(data, path, png)
        self.frames.append({"at": point["at"], "json": snap_copy, "png": png})

    def _pull_snapshot(self) -> None:
        result = self.rcon(
            "minegoon", "lane", self.lane_name, "snapshot",
        )
        if result.returncode != 0:
            raise RuntimeError((result.stdout or result.stderr or "snapshot failed").strip())

    def set_output(self, trip_dir: Path) -> None:
        self.review_dir = trip_dir / "review"
        self.review_dir.mkdir(parents=True, exist_ok=True)


def start_trip(
    *,
    lane_name: str,
    data_dir: Path,
    helper: str,
    config: ReviewConfig,
    goal_item: str,
    goal_count: int,
    rcon,
    state_dir,
    poll_sample,
    poll_inventory=None,
) -> TripRecorder | None:
    if not config.enabled:
        return None
    return TripRecorder(
        lane_name, data_dir, helper, config, goal_item, goal_count, rcon, state_dir, poll_sample, poll_inventory
    )


def finish_trip(
    recorder: TripRecorder | None,
    *,
    trip_dir: Path,
    record: dict,
    events_with_time: list[dict],
    data_dir: Path,
) -> dict:
    if recorder is None:
        return {"cost_usd": 0.0, "failures": []}
    recorder.set_output(trip_dir)
    config = recorder.config
    # Final frame if none were captured during the trip.
    if not recorder.frames:
        recorder.tick()
        if recorder.timeline:
            recorder._capture_frame(time.time(), recorder.timeline[-1])

    moments = detect(
        outcome=record.get("outcome", ""),
        reason=record.get("reason") or "",
        deaths=record.get("deaths", 0),
        stood_still=record.get("stood_still") or "",
        events=events_with_time,
        timeline=recorder.timeline,
        goal_item=recorder.goal_item,
        goal_count=recorder.goal_count,
    )
    failures: list[dict] = []
    total_cost = 0.0
    api_key, base_url = openrouter_settings(data_dir)
    job_log = _job_log(record, events_with_time)

    for index, moment in enumerate(moments):
        folder = recorder.review_dir / f"moment-{index:02d}-{moment.kind}"
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "moment.json").write_text(json.dumps(moment.__dict__, indent=2) + "\n")
        recorder._pull_snapshot()
        source = recorder.state_dir(recorder.data_dir, recorder.lane_name) / _SNAPSHOT_NAME
        shutil.copy(source, folder / "snapshot.json")
        data = load_snapshot(folder / "snapshot.json")
        path = [(p["block"][0], p["block"][2]) for p in recorder.timeline if p.get("block") and p["at"] <= moment.at + 60]
        render_map(data, path[-30:], folder / "map.png")
        (folder / "snapshot.txt").write_text(snapshot_text(data, path[-30:]))
        clip_frames = _clip_frames(recorder.frames, moment.at, config.clip_seconds)
        write_clip(clip_frames, folder / "clip.mp4")
        one_line = f"{moment.kind}: {moment.detail}"
        cost = 0.0
        if not config.snapshots_only and record.get("outcome") != "done":
            one_line, cost = review_failure(
                model=config.model,
                snapshot_text=(folder / "snapshot.txt").read_text(),
                job_log=job_log,
                frame_paths=clip_frames or [folder / "map.png"],
                api_key=api_key,
                base_url=base_url,
            )
            total_cost += cost
        failures.append({"moment": moment.__dict__, "summary": one_line, "cost_usd": cost})
        (folder / "summary.txt").write_text(one_line + "\n")

    review = {"cost_usd": total_cost, "failures": failures, "moments": [moment.__dict__ for moment in moments]}
    (trip_dir / "review.json").write_text(json.dumps(review, indent=2) + "\n")
    record["visual_review"] = review
    return review


def _clip_frames(frames: list[dict], at: int, clip_seconds: float) -> list[Path]:
    window = int(clip_seconds)
    chosen = [frame["png"] for frame in frames if abs(frame["at"] - at) <= window]
    if chosen:
        return chosen
    return [frame["png"] for frame in frames[-max(1, int(clip_seconds / 2)) :]]


def _job_log(record: dict, events: list[dict]) -> str:
    lines = [
        f"task {record.get('task')} outcome {record.get('outcome')} reason {record.get('reason')}",
        f"stood still: {record.get('stood_still')}",
        "events:",
    ]
    lines.extend(f"  t+{event.get('at', '?')} {event['kind']}: {event['detail']}" for event in events[-40:])
    lines.append("chat tail:")
    lines.extend(f"  {line}" for line in (record.get("chat") or [])[-15:])
    return "\n".join(lines)