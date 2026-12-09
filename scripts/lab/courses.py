"""Courses: the ground where a trip went wrong, kept so the same moment can be tried again in a minute.

A kept course is a snap the plugin took on trouble (48 blocks around the
helper, its spot, pack, health and food) promoted into lab/courses with a
`.yaml` that says where it came from and how to replay it: the trip's own
skill, asked again from that spot for a few more of its item. Every lane copies
its seed's world, so a course goes back at its own coordinates with the real
land around it, on a world put back fresh for every play. Built courses are
the moves suite's hand-made ones (trek, climb, pit, ravine, gap, swim,
breath), carved by long_tasks wherever the helper starts.

A course passes when its replay finishes in time, the helper lives, and no
process metric is over a limit set from good runs. Courses only grow: a course that passes is
kept as a check that it still does.
"""

from __future__ import annotations

import json
import shutil
import threading
import time
from dataclasses import dataclass, field
from pathlib import Path

import yaml

import long_tasks as lt
from lab import critic, trace
from lab.runner import (TPS_EVERY, TPS_FIRST, Lab, Lane, TripError, fresh_world, keep_trace, lane_command,
                        ticks_per_second)
from lab.scenes import DATA

COURSES = DATA / "courses"
MORE = 8
POLL = 2


@dataclass(frozen=True)
class Course:
    id: str
    seed: str
    replay: tuple[str, ...]
    limit: int
    sector: str = "moves"
    built: str | None = None
    kit: tuple[str, ...] = ()
    origin: dict = field(default_factory=dict)

    @property
    def kept(self) -> bool:
        return self.built is None

    @property
    def walks(self) -> bool:
        return self.built is not None or self.replay[0] == "goto"


def load_all(folder: Path = COURSES) -> list[Course]:
    """The built courses first, then every kept one."""
    found = [Course(task.id, "minegoon", ("goto",), task.timeout, "moves", task.course, task.kit)
             for task in lt.MOVES]
    for path in sorted(folder.glob("*.yaml")):
        raw = yaml.safe_load(path.read_text())
        found.append(Course(raw["id"], raw["seed"], tuple(str(part) for part in raw["replay"]), raw["limit"],
                            raw.get("sector", "?"), None, (), raw.get("origin", {})))
    return found


# Keeping


def keep(run: Path, verdicts: list[dict], folder: Path = COURSES) -> list[str]:
    """Promotes the snaps of trips that failed or broke a limit into courses. A snap within 8 blocks of one
    already kept from the same trip is the same ground, and is left. Returns the new course ids."""
    folder.mkdir(parents=True, exist_ok=True)
    kept_spots: dict[str, list[list[float]]] = {}
    for path in folder.glob("*.yaml"):
        raw = yaml.safe_load(path.read_text())
        kept_spots.setdefault(raw["origin"]["trip"], []).append(raw["origin"]["feet"])
    added = []
    for verdict in verdicts:
        if verdict["passed"] and not verdict.get("failing"):
            continue
        record_file = run / f"{verdict['id']}.json"
        if not record_file.exists():
            continue
        record = json.loads(record_file.read_text())
        for meta_file in sorted(run.glob(f"{verdict['id']}-*.json")):
            meta = json.loads(meta_file.read_text())
            if "feet" not in meta or not (meta_file.with_suffix(".nbt")).exists():
                continue
            feet = meta["feet"][:3]
            spots = kept_spots.setdefault(verdict["id"], [])
            if any(sum((a - b) ** 2 for a, b in zip(feet, spot)) < 64 for spot in spots):
                continue
            replay = replay_for(record, meta)
            if replay is None:
                continue
            spots.append(feet)
            course_id = meta["id"]
            shutil.copy(meta_file, folder / f"{course_id}.json")
            shutil.copy(meta_file.with_suffix(".nbt"), folder / f"{course_id}.nbt")
            moment = moment_at(verdict, meta["tick"])
            (folder / f"{course_id}.yaml").write_text(yaml.safe_dump({
                "id": course_id,
                "seed": record["seed"],
                "sector": record.get("sector"),
                "replay": replay,
                "limit": limit_for(replay),
                "origin": {"run": run.name, "trip": verdict["id"], "tick": meta["tick"], "why": meta["why"],
                           "about": meta.get("about"), "feet": feet, "revision": record.get("revision"),
                           "moment": moment},
            }, sort_keys=False, width=110))
            added.append(course_id)
    return added


def replay_for(record: dict, meta: dict) -> list[str] | None:
    """The trip's own skill again: a get for a few more of its item, or the same walk."""
    ask = str(record.get("ask") or "")
    words = ask.split()
    if len(words) == 3 and words[0] == "get" and words[1].isdigit():
        wanted, item = int(words[1]), words[2]
        held = sum(entry["n"] for entry in meta.get("items", []) if entry["item"] == item)
        return ["get", str(max(1, min(MORE, wanted - held))), item]
    if words[:1] == ["goto"]:
        return words
    return None


def limit_for(replay: list[str]) -> int:
    return 90 if replay[0] == "goto" else 60 + 20 * int(replay[1])


def moment_at(verdict: dict, tick: int) -> dict | None:
    """The flagged moment that holds a tick, with the judge's reading of it if there was one."""
    for moment in verdict.get("moments", []):
        if moment["start"] <= tick <= moment["end"] + 40:
            judged = moment.get("judge") or {}
            return {"kind": moment["kind"], "detail": moment["detail"][:200],
                    "pattern": (judged.get("pattern") or {}).get("pattern"),
                    "part": (judged.get("part") or {}).get("part"),
                    "remedy": (judged.get("mistake") or {}).get("remedy"),
                    "instead": (judged.get("mistake") or {}).get("instead")}
    return None


# Playing


def play(lane: Lane, course: Course, out: Path, revision: str) -> dict:
    """Places the course, replays it under a trace, and grades it with the critic."""
    trip_id = f"course-{course.id}"
    fresh_world(lane, course.seed)
    lane.fresh = False
    lt.prepare_lane(lane.old)
    if course.kept:
        library = lane.data / "plugins" / "Minegoon" / "courses"
        library.mkdir(parents=True, exist_ok=True)
        for suffix in (".json", ".nbt"):
            shutil.copy(COURSES / f"{course.id}{suffix}", library / f"{course.id}{suffix}")
        placed = lane_command(lane, "lab", "course", course.id)
        if not placed.startswith("Placed"):
            raise TripError(placed)
        command = list(course.replay)
        if command[0] == "get":
            # The pack comes back as it was, and a get is answered from the pack first.
            lt.in_lane(lane.old, "clear", lane.helper, f"minecraft:{command[2]}")
    else:
        lt.move_to(lane.old, lt.SPAWN)
        lt.hand_kit(lane.old, lt.Task(course.id, 0, "", 0, course.kit))
        command = ["goto", *lt.carve(lane.old, course.built)]
    lane_command(lane, "lab", "trace", "start", trip_id)
    before = lt.result_count(lane.data, lane.name)
    started = time.time()
    tps: list[float] = []
    lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, *command)
    outcome, line = wait(lane, course, before, started, tps)
    lane_command(lane, "lab", "trace", "stop")
    out.mkdir(parents=True, exist_ok=True)
    keep_trace(lane.folder / "traces" / f"{trip_id}.jsonl", out / f"{trip_id}.jsonl.gz")
    reached = line is not None and (line["trek"]["reached"] if course.walks
                                    else str(line.get("status", "")).lower() == "done")
    record = {"id": trip_id, "scenario": course.id, "sector": course.sector, "grade": "course",
              "seed": course.seed, "lane": lane.name, "revision": revision, "ask": " ".join(command),
              "outcome": outcome, "status": "done" if reached else outcome if outcome != "finished" else "failed",
              "reason": None if line is None or course.walks else line.get("reason"),
              "seconds": round(time.time() - started), "tps": tps, "probe": {}, "probe_met": reached,
              "trace": f"{trip_id}.jsonl.gz", "course": True}
    trip = trace.load(out / record["trace"]) if (out / record["trace"]).exists() else None
    verdict = critic.judge_trip(record, trip)
    record["passed"] = verdict.passed and not verdict.failing
    record["over"] = verdict.over
    record["failing"] = verdict.failing
    (out / f"{trip_id}.json").write_text(json.dumps(record, indent=2) + "\n")
    lt.say(f"[{lane.name}] {course.id}: {'pass' if record['passed'] else 'FAIL'} "
           f"({record['status']}{', over ' + ', '.join(verdict.over) if verdict.over else ''}) "
           f"in {record['seconds']}s")
    return record


def wait(lane: Lane, course: Course, before: int, started: float, tps: list[float]) -> tuple[str, dict | None]:
    key = "trek" if course.walks else "task"
    next_tps = started + TPS_FIRST
    while True:
        line = next((line for line in lt.new_results(lane.data, lane.name, before) if key in line), None)
        if line is not None:
            return "finished", line
        if not lt.running(lt.CONTAINER):
            return "crash", None
        now = time.time()
        if now - started >= course.limit:
            lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "stop")
            time.sleep(2)
            return "timeout", None
        if now >= next_tps:
            reading = ticks_per_second()
            if reading is not None:
                tps.append(reading)
            next_tps = now + TPS_EVERY
        time.sleep(POLL)


def suite(courses: list[Course], lab: Lab, out: Path, revision: str) -> list[dict]:
    """Plays the courses on the lab's lanes, one thread per lane."""
    queue = list(courses)
    records: list[dict] = []
    lock = threading.Lock()

    def work(lane: Lane) -> None:
        while True:
            with lock:
                if not queue:
                    return
                course = queue.pop(0)
            try:
                record = play(lane, course, out, revision)
            except (TripError, RuntimeError) as error:
                lt.say(f"[{lane.name}] {course.id} could not run: {error}")
                record = {"id": f"course-{course.id}", "scenario": course.id, "status": "harness",
                          "reason": str(error), "passed": False, "course": True}
            with lock:
                records.append(record)

    threads = [threading.Thread(target=work, args=(lane,)) for lane in lab.lanes]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    (out / "courses.json").write_text(json.dumps(
        [{key: record.get(key) for key in ("scenario", "passed", "status", "over", "seconds")} for record in records],
        indent=1) + "\n")
    return records
