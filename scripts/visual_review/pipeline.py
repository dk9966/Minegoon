from __future__ import annotations

import json
import shutil
import time
from dataclasses import dataclass, field
from pathlib import Path

from .config import ReviewConfig
from .moments import Moment, detect, update_baselines
from .render import load_snapshot, render_map, snapshot_text, write_clip
from .vision import openrouter_settings, review_moment

_SNAPSHOT_NAME = "harness-snapshot.json"
_PLACEABLES = ("crafting_table", "furnace", "chest", "barrel")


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
            self.next_snapshot = clock + self.config.sample_seconds / 2

    def _poll(self, clock: float) -> dict:
        point = self.poll_sample(self.helper, self.started)
        point["at"] = round(clock - self.started)
        if self.poll_inventory:
            held = self.poll_inventory(self.helper)
            if self.goal_item:
                point[f"have_{self.goal_item}"] = held.get(self.goal_item, 0)
                point["have"] = held.get(self.goal_item, 0)
            for item in _PLACEABLES:
                count = held.get(item)
                if count is not None:
                    point[f"inv_{item}"] = count
        return point

    def _capture_frame(self, clock: float, point: dict) -> None:
        assert self.review_dir is not None
        try:
            self._pull_snapshot()
        except RuntimeError:
            return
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
        # rcon(name, *args): the first argument is the container/server name.
        result = self.rcon(
            "minegoon-lab", "minegoon", "lane", self.lane_name, "snapshot",
        )
        if result.returncode != 0:
            raise RuntimeError((result.stdout or result.stderr or "snapshot failed").strip())

    def set_output(self, trip_dir: Path) -> None:
        self.review_dir = trip_dir / "review"
        self.review_dir.mkdir(parents=True, exist_ok=True)
        now = time.time()
        self.next_snapshot = now + 8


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
    trip_dir: Path | None = None,
) -> TripRecorder | None:
    if not config.enabled:
        return None
    recorder = TripRecorder(
        lane_name, data_dir, helper, config, goal_item, goal_count, rcon, state_dir, poll_sample, poll_inventory
    )
    if trip_dir is not None:
        recorder.set_output(trip_dir)
    return recorder


def finish_trip(
    recorder: TripRecorder | None,
    *,
    trip_dir: Path,
    record: dict,
    events_with_time: list[dict],
    data_dir: Path,
    baselines_root: Path | None = None,
) -> dict:
    if recorder is None:
        return {"cost_usd": 0.0, "issues": [], "failures": []}
    recorder.set_output(trip_dir)
    config = recorder.config
    trip_seconds = int(record.get("seconds") or 0)
    task_id = str(record.get("task") or "")

    if not recorder.frames:
        recorder.tick()
        if recorder.timeline:
            try:
                recorder._capture_frame(time.time(), recorder.timeline[-1])
            except RuntimeError:
                pass

    update_baselines(baselines_root, task_id, trip_seconds, events_with_time)

    moments = detect(
        outcome=record.get("outcome", ""),
        reason=record.get("reason") or "",
        deaths=record.get("deaths", 0),
        stood_still=record.get("stood_still") or "",
        events=events_with_time,
        timeline=recorder.timeline,
        goal_item=recorder.goal_item,
        goal_count=recorder.goal_count,
        task_id=task_id,
        trip_seconds=trip_seconds,
        baselines_root=baselines_root,
        sample_seconds=config.sample_seconds,
        max_moments=config.max_moments,
    )

    vision_rank = sorted(moments, key=lambda moment: -moment.waste_score)[: config.max_vision_moments]
    vision_at = {moment.at for moment in vision_rank}

    issues: list[dict] = []
    total_cost = 0.0
    api_key, base_url = openrouter_settings(data_dir)
    job_log = _job_log(record, events_with_time)

    for index, moment in enumerate(moments):
        folder = recorder.review_dir / f"moment-{index:02d}-{moment.kind}"
        folder.mkdir(parents=True, exist_ok=True)
        moment_payload = {**moment.__dict__}
        (folder / "moment.json").write_text(json.dumps(moment_payload, indent=2) + "\n")
        try:
            recorder._pull_snapshot()
            source = recorder.state_dir(recorder.data_dir, recorder.lane_name) / _SNAPSHOT_NAME
            shutil.copy(source, folder / "snapshot.json")
        except RuntimeError:
            (folder / "snapshot.json").write_text("{}")
            source = folder / "snapshot.json"
        data = load_snapshot(folder / "snapshot.json") if folder.joinpath("snapshot.json").stat().st_size > 2 else {}
        path = [(p["block"][0], p["block"][2]) for p in recorder.timeline if p.get("block") and p["at"] <= moment.at + 60]
        if data:
            render_map(data, path[-30:], folder / "map.png")
            (folder / "snapshot.txt").write_text(snapshot_text(data, path[-30:]))
        else:
            (folder / "snapshot.txt").write_text(f"(no snapshot) {moment.detail}")
        clip_frames = _clip_frames(recorder.frames, moment.at, config.clip_seconds)
        write_clip(clip_frames, folder / "clip.mp4")
        one_line = f"{moment.kind}: {moment.detail}"
        cost = 0.0
        use_vision = not config.snapshots_only and moment.at in vision_at
        if use_vision:
            one_line, cost = review_moment(
                model=config.model,
                moment_kind=moment.kind,
                snapshot_text=(folder / "snapshot.txt").read_text(),
                job_log=job_log,
                frame_paths=clip_frames or ([folder / "map.png"] if (folder / "map.png").exists() else []),
                api_key=api_key,
                base_url=base_url,
            )
            total_cost += cost
        issues.append({
            "moment": moment_payload,
            "summary": one_line,
            "cost_usd": cost,
            "waste_score": moment.waste_score,
        })
        (folder / "summary.txt").write_text(one_line + "\n")

    review = {
        "cost_usd": total_cost,
        "issues": issues,
        "failures": issues,
        "moments": [moment.__dict__ for moment in moments],
        "time_wasters": _rank_issues(issues, task_id, record.get("repeat", 0)),
    }
    (trip_dir / "review.json").write_text(json.dumps(review, indent=2) + "\n")
    frame_pngs = [frame["png"] for frame in recorder.frames if frame.get("png")]
    if frame_pngs:
        write_clip(frame_pngs, trip_dir / "spectator.mp4")
        (trip_dir / "review" / "frames").mkdir(parents=True, exist_ok=True)
        for index, frame in enumerate(recorder.frames):
            png = frame.get("png")
            target = trip_dir / "review" / "frames" / f"{index:04d}.png"
            # frames are already written into review/frames, so only copy when the source differs
            if png and png.exists() and png.resolve() != target.resolve():
                shutil.copy(png, target)
    record["visual_review"] = review
    return review


def _rank_issues(issues: list[dict], task_id: str, repeat: int) -> list[dict]:
    ranked = sorted(issues, key=lambda row: -float(row.get("waste_score", 0)))
    return [
        {
            "task": task_id,
            "repeat": repeat,
            "waste_score": row.get("waste_score", 0),
            "kind": (row.get("moment") or {}).get("kind"),
            "summary": row.get("summary"),
        }
        for row in ranked
    ]


def _clip_frames(frames: list[dict], at: int, clip_seconds: float) -> list[Path]:
    window = int(clip_seconds)
    chosen = [frame["png"] for frame in frames if abs(frame["at"] - at) <= window]
    if chosen:
        return chosen
    return [frame["png"] for frame in frames[-max(1, int(clip_seconds / 2)) :]]


def _job_log(record: dict, events: list[dict]) -> str:
    lines = [
        f"task {record.get('task')} outcome {record.get('outcome')} seconds {record.get('seconds')} "
        f"reason {record.get('reason')}",
        f"stood still: {record.get('stood_still')}",
        "events:",
    ]
    lines.extend(f"  t+{event.get('at', '?')} {event['kind']}: {event['detail']}" for event in events[-50:])
    lines.append("chat tail:")
    lines.extend(f"  {line}" for line in (record.get("chat") or [])[-15:])
    return "\n".join(lines)