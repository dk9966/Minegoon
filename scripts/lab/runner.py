"""Runs scenarios in lab lanes and writes one record of facts per trip, with its trace.

The record holds what the critic needs and nothing it has to guess: what was
asked, where, what the helper held and the player's chest held before and
after, the ticks per second, and the trace. Judging happens in critic.py.

Each lane is a world copied from a seed's template. Before a trip the lane is
put back to the template, the base is built on a site the site finder picked,
and the helper is placed at the base's door with the scenario's kit.
"""

from __future__ import annotations

import gzip
import hashlib
import json
import os
import re
import shutil
import threading
import time
from dataclasses import dataclass, field
from fnmatch import fnmatch
from pathlib import Path

import long_tasks as lt
from lab.scenes import TIMES, Scenario

SITES = lt.LAB / "sites"
RESULTS = lt.ROOT / "scripts" / "results" / "test-loop"
TPS_FIRST = 10
TPS_EVERY = 30
POLL = 3


class TripError(RuntimeError):
    pass


@dataclass
class Lane:
    name: str
    helper: str
    data: Path
    seed: str | None = None
    fresh: bool = False

    @property
    def old(self) -> lt.Lane:
        """The same lane as long_tasks.py sees it, for the helpers shared with it."""
        return lt.Lane(self.name, self.helper, self.data, [])

    @property
    def folder(self) -> Path:
        return lt.state_dir(self.data, self.name)


@dataclass(frozen=True)
class Job:
    scenario: Scenario
    seed: str
    site: int
    repeat: int

    @property
    def id(self) -> str:
        return f"{self.scenario.id}-{self.seed}-s{self.site}-r{self.repeat}"


@dataclass
class Lab:
    data: Path
    lanes: list[Lane] = field(default_factory=list)


def open_lab(jar: Path | None) -> Lab:
    """The lab to run on: a bare Paper server named by LAB_RCON and LAB_DATA, or the Docker suite server."""
    if lt.BARE:
        data = Path(os.environ.get("LAB_DATA", ""))
        if not (data / "plugins" / "Minegoon").is_dir():
            raise SystemExit("LAB_DATA must name the bare server's folder, with plugins/Minegoon in it.")
        names = os.environ.get("LAB_LANES", ",".join(lt.LANES)).split(",")
        lanes = [Lane(name, lt.helper_name(name), data, seed="minegoon") for name in names]
        return Lab(data, [lane for lane in lanes if lane_alive(lane)])
    assert jar is not None
    if lt.stop_practice():
        import atexit
        atexit.register(lt.start_practice)
    data = lt.start_suite(jar)
    return Lab(data, [Lane(name, lt.helper_name(name), data, seed="minegoon", fresh=True) for name in lt.LANES])


def lane_alive(lane: Lane) -> bool:
    answer = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "status")
    return answer.returncode == 0 and lane.helper in lt.clean(answer.stdout)


def lane_command(lane: Lane, *args: str) -> str:
    answer = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, *args)
    text = lt.clean(answer.stdout or answer.stderr)
    if answer.returncode != 0:
        raise TripError(f"{' '.join(args)}: {text or 'no answer'}")
    return text


def wait_answer(lane: Lane, before: int, key: str, match, timeout: int) -> dict:
    """The first new results.jsonl line under `key` that `match` accepts."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        for line in lt.new_results(lane.data, lane.name, before):
            if key in line and match(line[key]):
                return line[key]
        time.sleep(POLL)
    raise TripError(f"no {key} answer in {timeout}s")


def fresh_world(lane: Lane, seed: str) -> None:
    """The lane back to its seed's template, unless nothing has touched it since."""
    if lane.fresh and lane.seed == seed:
        return
    lt.put_world_back(lane.old, lt.template_for(seed))
    lane.seed = seed
    lane.fresh = True


# Sites


def find_sites(lane: Lane, scenario: Scenario, seed: str) -> list[dict]:
    """The scenario's sites on this seed, each checked for a route to its target. Cached per seed."""
    cache_file = SITES / f"{seed}.json"
    cache = json.loads(cache_file.read_text()) if cache_file.exists() else {}
    stamp = hashlib.sha1(scenario.stamp.encode()).hexdigest()[:12]
    known = cache.get(scenario.id)
    if known and known.get("stamp") == stamp:
        return known["sites"]
    fresh_world(lane, seed)
    query_dir = lane.data / "plugins" / "Minegoon" / "queries"
    query_dir.mkdir(parents=True, exist_ok=True)
    (query_dir / f"{scenario.id}.json").write_text(json.dumps(scenario.site.query(scenario.id)))
    before = lt.result_count(lane.data, lane.name)
    lane_command(lane, "lab", "sites", f"queries/{scenario.id}.json")
    answer = wait_answer(lane, before, "sites", lambda found: found.get("id") == scenario.id, 1200)
    if "error" in answer:
        raise TripError(f"site search for {scenario.id} failed: {answer['error']}")
    sites = []
    for found in answer["found"]:
        site = {"at": found["at"], "counts": found["counts"], "nearest": found["nearest"]}
        site.update(solvable(lane, scenario, site))
        sites.append(site)
    cache[scenario.id] = {"stamp": stamp, "sites": sites, "searched": answer.get("chunks")}
    SITES.mkdir(parents=True, exist_ok=True)
    cache_file.write_text(json.dumps(cache, indent=1) + "\n")
    lt.say(f"[{lane.name}] {scenario.id} on {seed}: {len(sites)} sites, "
           f"{sum(1 for site in sites if site['solvable'])} with a route to the target")
    return sites


def solvable(lane: Lane, scenario: Scenario, site: dict) -> dict:
    """Whether the helper's own route search reaches the target from the base's door, on the untouched world.
    An impossible control has nothing to reach, so any site that passed its search will do."""
    if scenario.probe.impossible:
        return {"solvable": True, "best_ticks": None}
    target = scenario.site.target
    if target is None or target.name not in site["nearest"]:
        return {"solvable": target is None, "best_ticks": None}
    start = door(scenario, site)
    goal = site["nearest"][target.name]
    reach = bool(target.blocks)
    if not reach:
        goal = [goal[0], goal[1] + 1, goal[2]]
    before = lt.result_count(lane.data, lane.name)
    lane_command(lane, "lab", "measure", *map(str, start), *map(str, goal), *(["reach"] if reach else []))
    measured = wait_answer(lane, before, "measure", lambda answer: answer.get("from") == start, 180)
    return {"solvable": bool(measured.get("complete")), "best_ticks": measured.get("ticks"),
            "best_blocks": measured.get("blocks"), "goal": goal}


def door(scenario: Scenario, site: dict) -> list[int]:
    x, y, z = site["at"]
    dx, dy, dz = scenario.base.start if scenario.base else (0, 0, 0)
    return [x + dx, y + dy, z + dz]


# One trip


def run_trip(lane: Lane, job: Job, site: dict, out: Path, revision: str) -> dict:
    scenario = job.scenario
    mark = f"[{lane.name}] {job.id}"
    lt.say(f"{mark}: {scenario.ask.describe()} from {site['at']}")
    fresh_world(lane, job.seed)
    lane.fresh = False
    stage(lane, scenario, site)
    chest_before = chests(lane, scenario, site)
    trace_dir = lane.folder / "traces"
    trace_file = trace_dir / f"{job.id}.jsonl"
    lane_command(lane, "lab", "trace", "start", job.id)
    before = lt.result_count(lane.data, lane.name)
    started = time.time()
    tps: list[float] = []
    launch = lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, *scenario.ask.command(lane.helper))
    launched = lt.clean(launch.stdout or launch.stderr)
    if scenario.ask.say and "OpenRouter key" in launched:
        raise TripError("a spoken ask needs OPENROUTER_API_KEY or openrouter.api-key in the lab's config.yml")
    outcome, lines = wait_end(lane, scenario, before, started, tps)
    seconds = round(time.time() - started)
    lane_command(lane, "lab", "trace", "stop")
    held = lt.inventory(lane.helper)
    chest_after = chests(lane, scenario, site)
    record = {
        "id": job.id,
        "scenario": scenario.id,
        "catalog": scenario.catalog,
        "sector": scenario.sector,
        "grade": scenario.grade,
        "ask": scenario.ask.describe(),
        "seed": job.seed,
        "site": job.site,
        "repeat": job.repeat,
        "lane": lane.name,
        "revision": revision,
        "at": site["at"],
        "door": door(scenario, site),
        "base_box": list(scenario.base.extent(*site["at"])) if scenario.base else None,
        "best_ticks": site.get("best_ticks"),
        "best_blocks": site.get("best_blocks"),
        "limit": scenario.limit,
        "outcome": outcome,
        "status": status(scenario, lines, outcome),
        "reason": reason(lines),
        "seconds": seconds,
        "launched": launched,
        "inventory": held,
        "chests_before": chest_before,
        "chests_after": chest_after,
        "tps": tps,
        "probe": {"holds": scenario.probe.holds, "impossible": scenario.probe.impossible,
                  "won": scenario.probe.won},
        "results": lines,
        "trace": f"{job.id}.jsonl.gz",
    }
    record["probe_met"] = probe_met(scenario, record)
    record["stage"] = stage_reached(scenario, held)
    out.mkdir(parents=True, exist_ok=True)
    keep_trace(trace_file, out / record["trace"])
    for snap in sorted((lane.folder / "snaps").glob(f"{job.id}-*")):
        shutil.copy(snap, out / snap.name)
    (out / f"{job.id}.json").write_text(json.dumps(record, indent=2) + "\n")
    lt.say(f"{mark}: {record['status']} in {seconds}s, probe {'met' if record['probe_met'] else 'not met'}")
    return record


def stage(lane: Lane, scenario: Scenario, site: dict) -> None:
    """Puts the scene in place: reset, the base, the helper at its door, protection, kit, time and weather."""
    old = lane.old
    lt.prepare_lane(old)
    x, y, z = site["at"]
    if scenario.base:
        for command in scenario.base.commands(x, y, z):
            lt.in_lane(old, *command)
        # The zone is set around where the helper stands, so it stands in the base for that.
        lt.in_lane(old, "tp", lane.helper, f"{x + 0.5}", str(y), f"{z + 0.5}")
        radius = max(abs(part) for part in scenario.base.box) + 1
        lane_command(lane, "protect", str(radius))
    sx, sy, sz = door(scenario, site)
    lt.in_lane(old, "tp", lane.helper, f"{sx + 0.5}", str(sy), f"{sz + 0.5}")
    lt.in_lane(old, "execute", "as", lane.helper, "at", "@s", "run", "spawnpoint", "@s", "~", "~", "~")
    lt.hand_kit(old, lt.Task(scenario.id, 0, "", 0, scenario.kit))
    lt.in_lane(old, "time", "set", str(TIMES[scenario.time]))
    lt.in_lane(old, "weather", scenario.weather)


def wait_end(lane: Lane, scenario: Scenario, before: int, started: float, tps: list[float]) -> tuple[str, list[dict]]:
    next_tps = started + TPS_FIRST
    while True:
        lines = lt.new_results(lane.data, lane.name, before)
        if ended(scenario, lines):
            return "finished", lines
        if not lt.running(lt.CONTAINER):
            return "crash", lines
        now = time.time()
        if now - started >= scenario.limit:
            lt.rcon(lt.CONTAINER, "minegoon", "lane", lane.name, "stop")
            time.sleep(2)
            return "timeout", lt.new_results(lane.data, lane.name, before)
        if now >= next_tps:
            reading = ticks_per_second()
            if reading is not None:
                tps.append(reading)
            next_tps = now + TPS_EVERY
        time.sleep(POLL)


def ended(scenario: Scenario, lines: list[dict]) -> bool:
    if scenario.ask.spar:
        return any("spar" in line for line in lines)
    if scenario.ask.say:
        return lt.conversation_end(lines) is not None
    return any("task" in line for line in lines)


def status(scenario: Scenario, lines: list[dict], outcome: str) -> str:
    if outcome != "finished":
        return outcome
    if scenario.ask.spar:
        fight = next(line["spar"] for line in lines if "spar" in line)
        return "won" if fight.get("won") else "died" if fight.get("died") else "lost"
    end = lt.conversation_end(lines) if scenario.ask.say else next(line for line in lines if "task" in line)
    if end and "desk" in end:
        return "answered" if end["desk"]["ok"] else "refused"
    return str((end or {}).get("status", outcome)).lower()


def reason(lines: list[dict]) -> str | None:
    for line in reversed(lines):
        if line.get("reason"):
            return line["reason"]
    return None


def ticks_per_second() -> float | None:
    """Ticks per second over the last 5 seconds, from Paper's `mspt`: "... from last 5s, 10s, 1m:" then
    avg/min/max milliseconds a tick for each. A tick under 50 ms is a full 20 a second. A short window, so a
    world put back a minute ago does not read as lag now."""
    text = re.sub("§.", "", lt.clean(lt.rcon(lt.CONTAINER, "mspt").stdout))
    numbers = [number for number in lt.parse_numbers(text.partition(":")[2]) if number > 0]
    return round(min(20.0, 1000 / numbers[0]), 1) if numbers else None


ITEM = re.compile(r'id: "minecraft:([a-z0-9_]+)"[^}]*?count: (\d+)|count: (\d+)[^}]*?id: "minecraft:([a-z0-9_]+)"')


def chests(lane: Lane, scenario: Scenario, site: dict) -> dict[str, dict[str, int]]:
    """What each of the player's chests holds, item to count, keyed by "x y z"."""
    if not scenario.base:
        return {}
    held: dict[str, dict[str, int]] = {}
    for spot in scenario.base.chest_spots(*site["at"]):
        text = lt.in_lane(lane.old, "data", "get", "block", *map(str, spot), "Items")
        counts: dict[str, int] = {}
        for match in ITEM.finditer(text):
            item = match.group(1) or match.group(4)
            counts[item] = counts.get(item, 0) + int(match.group(2) or match.group(3))
        held[" ".join(map(str, spot))] = counts
    return held


def probe_met(scenario: Scenario, record: dict) -> bool:
    probe = scenario.probe
    if probe.impossible:
        return record["status"] in ("blocked", "refused")
    if probe.won:
        return record["status"] == "won"
    return all(holds(record["inventory"], pattern) >= count for pattern, count in probe.holds.items())


def holds(inventory: dict[str, int], pattern: str) -> int:
    """How many of an item, or of every item a pattern such as *_log matches."""
    return sum(count for item, count in inventory.items() if fnmatch(item, pattern))


def stage_reached(scenario: Scenario, inventory: dict[str, int]) -> int:
    """How many quarter-way marks the inventory passed, 0 to 4."""
    return sum(1 for mark in scenario.probe.stages()
               if all(holds(inventory, pattern) >= count for pattern, count in mark.items()))


def keep_trace(source: Path, dest: Path) -> None:
    if not source.exists():
        return
    with source.open("rb") as raw, gzip.open(dest, "wb") as packed:
        shutil.copyfileobj(raw, packed)


# Many trips


def plan(scenarios: list[Scenario], seeds: list[str] | None, repeats: int | None) -> list[Job]:
    """Every scenario on every seed it names, each repeat on the next of its sites."""
    jobs = []
    for scenario in scenarios:
        for seed in seeds or scenario.seeds:
            for repeat in range(1, (repeats or scenario.repeats) + 1):
                jobs.append(Job(scenario, seed, (repeat - 1) % max(1, scenario.site.pick), repeat))
    return jobs


def run(jobs: list[Job], lab: Lab, out: Path, revision: str) -> list[dict]:
    """Runs the jobs on the lab's lanes, one thread per lane, and returns the records."""
    queue = list(jobs)
    records: list[dict] = []
    lock = threading.Lock()

    def work(lane: Lane) -> None:
        while True:
            with lock:
                if not queue:
                    return
                job = queue.pop(0)
            record = run_job(lane, job, out, revision)
            with lock:
                records.append(record)

    threads = [threading.Thread(target=work, args=(lane,)) for lane in lab.lanes]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    return records


def run_job(lane: Lane, job: Job, out: Path, revision: str) -> dict:
    try:
        sites = find_sites(lane, job.scenario, job.seed)
        usable = [site for site in sites if site["solvable"]]
        if not usable:
            return skipped(job, lane, "no site on this seed has the scenario's target in reach", revision)
        site = usable[job.site % len(usable)]
        return run_trip(lane, Job(job.scenario, job.seed, sites.index(site), job.repeat), site, out, revision)
    except (TripError, RuntimeError) as error:
        lt.say(f"[{lane.name}] {job.id} could not run: {error}")
        lane.fresh = False
        record = skipped(job, lane, str(error), revision)
        record["status"] = "harness"
        return record


def skipped(job: Job, lane: Lane, why: str, revision: str) -> dict:
    return {"id": job.id, "scenario": job.scenario.id, "catalog": job.scenario.catalog,
            "sector": job.scenario.sector, "grade": job.scenario.grade, "seed": job.seed, "site": job.site,
            "repeat": job.repeat, "lane": lane.name, "revision": revision, "status": "skipped", "reason": why,
            "probe_met": False}


def output_dir(name: str) -> Path:
    dest = RESULTS / name
    if dest.exists():
        dest.rename(RESULTS / f"{name}-old-{time.strftime('%H%M%S')}")
    dest.mkdir(parents=True)
    return dest
