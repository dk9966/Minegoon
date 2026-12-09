"""The automatic fix loop: pick the largest unfixed failure, have a coding agent try one change, keep it or not.

Each turn:

1. Pick the largest group of failures not yet fixed, by the judge's pattern,
   from the failing courses and the last graded suite.
2. Run the fixer in the loop's own worktree on its own branch. It writes its
   hypothesis in the journal and makes one change.
3. Refuse a change that touches the graders, scenarios, limits or lab data.
4. Build, load the jar, and check from cheapest to dearest: the group's own
   courses must get better, no course that passed may fail, and no sector of
   the quick suite may drop by more than the control reruns show it moves by
   chance.
5. Keep the change as a commit, or put the code back and keep only the
   journal entry. Every few kept changes, run the held-out seeds; a drop there
   sends the branch back to the last good point.

Caps on changes, trips and dollars per day stop it. It never deploys.
"""

from __future__ import annotations

import json
import os
import shlex
import subprocess
import time
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path

import yaml

from lab.judge import Taxonomy
from lab.scenes import DATA

ROOT = DATA.parent
SETTINGS = DATA / "loop.yaml"
STATE = ROOT / "infra" / "lab" / "loop-state.json"
PAGES_PER_PROMPT = 3
PAGE_CHARACTERS = 6000
ADVICE = 3


# Settings and state


@dataclass(frozen=True)
class Settings:
    branch: str
    worktree: Path
    fixer: tuple[str, ...]
    fixer_minutes: int
    budget: dict[str, float]
    quick: dict
    held_out: dict
    held_out_every: int
    control_every: int
    skip_patterns: tuple[str, ...]
    journal: str
    protected: tuple[str, ...]

    @staticmethod
    def load(path: Path = SETTINGS) -> Settings:
        raw = yaml.safe_load(path.read_text())
        fixer = shlex.split(os.environ["LAB_FIXER"]) if os.environ.get("LAB_FIXER") else raw["fixer"]
        return Settings(raw["branch"], ROOT / raw["worktree"], tuple(fixer), raw["fixer_minutes"], raw["budget"],
                        raw["quick"], raw["held_out"], raw["held_out_every"], raw["control_every"],
                        tuple(raw["skip_patterns"]), raw["journal"], tuple(raw["protected"]))


@dataclass
class State:
    day: str = ""
    changes: int = 0
    trips: int = 0
    dollars: float = 0.0
    turn: int = 0
    kept: int = 0
    last_good: str = ""
    courses: dict[str, bool] = field(default_factory=dict)
    sectors: dict[str, list[int]] = field(default_factory=dict)
    noise: dict[str, int] = field(default_factory=dict)
    held_out: dict[str, list[int]] = field(default_factory=dict)
    groups: dict[str, dict] = field(default_factory=dict)

    @staticmethod
    def load(path: Path = STATE) -> State:
        return State(**json.loads(path.read_text())) if path.exists() else State()

    def save(self, path: Path = STATE) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(self.__dict__, indent=1) + "\n")

    def new_day(self, today: str) -> None:
        if self.day != today:
            self.day, self.changes, self.trips, self.dollars = today, 0, 0, 0.0

    def over_budget(self, budget: dict[str, float]) -> str | None:
        for name, used in (("changes", self.changes), ("trips", self.trips), ("dollars", self.dollars)):
            if used >= budget[name]:
                return f"the day's {name} cap of {budget[name]} is reached"
        return None


# Decisions. Pure, so they are tested on their own.


@dataclass(frozen=True)
class Group:
    pattern: str
    part: str | None
    remedy: str | None
    advice: tuple[str, ...]
    courses: tuple[str, ...]
    pages: tuple[Path, ...]

    @property
    def size(self) -> int:
        return len(self.courses) + len(self.pages)


def pick_group(failing_courses: list[dict], verdicts: list[tuple[Path, dict]], skip: tuple[str, ...],
               given_up: set[str] = frozenset()) -> Group | None:
    """The largest group of failures by the judge's pattern: failing kept courses by the pattern of the
    moment they were kept from, and flagged moments of failed trips. Patterns the loop has given up on,
    and the setup's, are left out. The group carries the part and the remedy the judge named most, and
    its distinct one-line advice."""
    courses: dict[str, list[str]] = defaultdict(list)
    pages: dict[str, list[Path]] = defaultdict(list)
    parts: dict[str, Counter] = defaultdict(Counter)
    remedies: dict[str, Counter] = defaultdict(Counter)
    advice: dict[str, dict[str, None]] = defaultdict(dict)

    def heard(pattern: str, part: str | None, remedy: str | None, instead: str | None) -> None:
        parts[pattern][part] += 1
        if remedy and remedy != "none":
            remedies[pattern][remedy] += 1
        if instead:
            advice[pattern][instead] = None

    for course in failing_courses:
        moment = (course.get("origin") or {}).get("moment") or {}
        if moment.get("pattern"):
            courses[moment["pattern"]].append(course["id"])
            heard(moment["pattern"], moment.get("part"), moment.get("remedy"), moment.get("instead"))
    for run, verdict in verdicts:
        if verdict["passed"] and not verdict.get("failing"):
            continue
        for number, moment in enumerate(verdict["moments"], 1):
            judged = moment.get("judge")
            if judged:
                pattern = judged["pattern"]["pattern"]
                pages[pattern].append(run / "pages" / f"{verdict['id']}-m{number}.txt")
                heard(pattern, judged["part"]["part"], judged["mistake"].get("remedy"), judged["mistake"].get("instead"))
    sizes = {pattern: len(courses[pattern]) + len(pages[pattern]) for pattern in set(courses) | set(pages)
             if pattern not in skip and pattern not in given_up}
    if not sizes:
        return None
    pattern = max(sorted(sizes), key=lambda name: sizes[name])
    part = parts[pattern].most_common(1)[0][0] if parts[pattern] else None
    remedy = remedies[pattern].most_common(1)[0][0] if remedies[pattern] else None
    return Group(pattern, part, remedy, tuple(advice[pattern])[:ADVICE], tuple(courses[pattern]),
                 tuple(pages[pattern]))


def refused(changed: list[str], protected: tuple[str, ...], journal: str) -> list[str]:
    """The changed paths the fixer may not touch."""
    return [path for path in changed if path != journal
            and any(path == guard.rstrip("/") or path.startswith(guard if guard.endswith("/") else guard + "/")
                    or path == guard for guard in protected)]


def sector_scores(verdicts: list[dict]) -> dict[str, list[int]]:
    """Per sector, [passed, counted], counting only trips whose setup was sound."""
    scores: dict[str, list[int]] = defaultdict(lambda: [0, 0])
    for verdict in verdicts:
        if verdict.get("setup_ok"):
            scores[verdict.get("sector") or "?"][1] += 1
            scores[verdict.get("sector") or "?"][0] += bool(verdict["passed"])
    return dict(scores)


def worse_sectors(before: dict[str, list[int]], after: dict[str, list[int]], noise: dict[str, int]) -> list[str]:
    """Sectors whose passes dropped by more than they move by chance."""
    return sorted(sector for sector, (passed, _) in before.items()
                  if after.get(sector, [0, 0])[0] < passed - noise.get(sector, 0))


def control_noise(first: dict[str, list[int]], second: dict[str, list[int]], noise: dict[str, int]) -> dict[str, int]:
    """The most each sector has moved between two runs of the same build, so far."""
    out = dict(noise)
    for sector in set(first) | set(second):
        moved = abs(first.get(sector, [0, 0])[0] - second.get(sector, [0, 0])[0])
        out[sector] = max(out.get(sector, 0), moved)
    return out


def broken_courses(before: dict[str, bool], after: dict[str, bool]) -> list[str]:
    return sorted(course for course, passed in before.items() if passed and not after.get(course, False))


# The prompt


def prompt(group: Group, turn: int, journal: str, settings: Settings, taxonomy: Taxonomy) -> str:
    pages = []
    for path in group.pages[:PAGES_PER_PROMPT]:
        if path.exists():
            pages.append(f"--- {path.name} ---\n{path.read_text()[:PAGE_CHARACTERS]}")
    recent = "\n## ".join(journal.split("\n## ")[-3:]) if "\n## " in journal else ""
    advice = "".join(f"\n    - {line}" for line in group.advice)
    return f"""You are improving Minegoon, a helper that plays Minecraft as a bot player, a Paper plugin in Java in
this repository. Read AGENTS.md and docs/06-agent-design.md before changing anything.

The test lab found this group of failures, the largest one not yet fixed:

  failure: {group.pattern}: {taxonomy.looks(group.pattern)}
  usually the fault of: {group.part or 'unknown'}
  what the helper should have done, by the judge: {taxonomy.remedy(group.remedy)}{advice}
  seen in {len(group.courses)} kept courses ({', '.join(group.courses) or 'none'}) and {len(group.pages)} flagged
  moments of failed trips. Each moment's page follows: the task, the helper's body every half second, what
  happened, and the blocks around it as lettered slices.

Rules:
- One hypothesis, one change. First, under the heading "## Change {turn}" in {settings.journal}, write what you think
  causes this failure and what you will change, in two or three plain sentences. Then make that change.
- Do not change anything under {', '.join(settings.protected)}, other than the journal. The lab grades the change
  with the courses and scenarios as they are.
- Keep the change small and in the style of the code around it. Prefer a general fix in the route search, the
  body or the foreman over a special case for this one place.
- Run `cd server && ./gradlew test -q --no-daemon` and make it pass.
- Do not commit, push or deploy. The loop builds, tests in the game, and commits or reverts.

Recent journal entries:
{recent or '(none yet)'}

{chr(10).join(pages)}
"""


# The driver


class Loop:
    """Runs turns until a cap is hit or there is nothing left to try, on a bench that plays courses and suites."""

    def __init__(self, settings: Settings, state: State, bench: Bench):
        self.settings = settings
        self.state = state
        self.bench = bench

    # Git in the worktree

    def git(self, *args: str, check: bool = True) -> str:
        done = subprocess.run(["git", *args], cwd=self.settings.worktree, text=True, capture_output=True)
        if check and done.returncode != 0:
            raise RuntimeError(f"git {' '.join(args)}: {done.stderr.strip()}")
        return done.stdout.strip()

    def worktree(self) -> None:
        if (self.settings.worktree / ".git").exists():
            return
        branch, where = self.settings.branch, str(self.settings.worktree)
        exists = subprocess.run(["git", "rev-parse", "--verify", "-q", branch], cwd=ROOT,
                                capture_output=True).returncode == 0
        subprocess.run(["git", "worktree", "add", *([where, branch] if exists else ["-b", branch, where])],
                       cwd=ROOT, check=True)

    def changed(self) -> list[str]:
        listed = self.git("status", "--porcelain", "--untracked-files=all")
        return sorted(line[3:].split(" -> ")[-1] for line in listed.splitlines() if line.strip())

    def put_code_back(self) -> None:
        """Every change undone except the journal entry, which stays as the record of the try."""
        journal = self.settings.worktree / self.settings.journal
        kept = journal.read_text() if journal.exists() else None
        self.git("checkout", "--", ".")
        self.git("clean", "-fdq")
        if kept is not None:
            journal.parent.mkdir(parents=True, exist_ok=True)
            journal.write_text(kept)

    # One turn

    def turn(self) -> bool:
        """One change tried. False when there is nothing left to try or a cap is reached."""
        self.state.new_day(time.strftime("%Y-%m-%d", time.gmtime()))
        stop = self.state.over_budget(self.settings.budget)
        if stop:
            self.say(f"Stopping: {stop}.")
            return False
        given_up = {name for name, group in self.state.groups.items() if group.get("tries", 0) >= 3}
        group = pick_group(self.bench.failing_courses(self.state.courses), self.bench.latest_verdicts(),
                           self.settings.skip_patterns, given_up)
        if group is None:
            self.say("Nothing left to try: every failure group is fixed, the setup's, or given up after 3 tries.")
            return False
        self.state.turn += 1
        self.state.changes += 1
        turn = self.state.turn
        tries = self.state.groups.setdefault(group.pattern, {"tries": 0, "fixed": False})
        tries["tries"] += 1
        self.say(f"Change {turn}: {group.pattern} ({group.size} failures), try {tries['tries']}")
        journal = self.settings.worktree / self.settings.journal
        journal.parent.mkdir(parents=True, exist_ok=True)
        if not journal.exists():
            journal.write_text("# Fix loop journal\n\nOne entry per change the loop tried, kept or not.\n")
        with journal.open("a") as entry:
            entry.write(f"\n## Change {turn}\n\nGroup: {group.pattern}, {group.size} failures, "
                        f"blamed on {group.part or 'unknown'}. Started {time.strftime('%Y-%m-%d %H:%M UTC', time.gmtime())}.\n\n")
        verdict, detail = self.attempt(group, turn, journal.read_text())
        with journal.open("a") as entry:
            entry.write(f"\nResult: {verdict}. {detail}\n")
        if verdict == "kept":
            self.git("add", "-A")
            self.git("commit", "-q", "-m", f"Lab change {turn}: {group.pattern}\n\n{detail}")
            self.state.kept += 1
            tries["fixed"] = True
            self.bench.judge_last()
            if self.state.kept % self.settings.held_out_every == 0:
                self.held_out_check()
        else:
            self.put_code_back()
            self.git("add", self.settings.journal)
            self.git("commit", "-q", "-m", f"Lab journal: change {turn} on {group.pattern} {verdict}\n\n{detail}")
        if self.state.turn % self.settings.control_every == 0:
            self.control()
        self.state.dollars += self.bench.take_spent()
        self.state.save()
        return True

    def attempt(self, group: Group, turn: int, journal: str) -> tuple[str, str]:
        text = prompt(group, turn, journal, self.settings, self.bench.taxonomy)
        command = [part.replace("{cwd}", str(self.settings.worktree)).replace("{prompt}", text)
                   for part in self.settings.fixer]
        try:
            subprocess.run(command, cwd=self.settings.worktree, timeout=self.settings.fixer_minutes * 60,
                           capture_output=True, text=True)
        except subprocess.TimeoutExpired:
            return "reverted", f"the fixer ran past {self.settings.fixer_minutes} minutes"
        except FileNotFoundError:
            raise SystemExit(f"No fixer at {command[0]}; set fixer in lab/loop.yaml or LAB_FIXER.")
        changed = self.changed()
        code = [path for path in changed if path != self.settings.journal]
        if not code:
            return "reverted", "the fixer changed no code"
        bad = refused(changed, self.settings.protected, self.settings.journal)
        if bad:
            return "refused", f"it touched what grades it: {', '.join(bad)}"
        jar = self.bench.build(self.settings.worktree)
        if jar is None:
            return "reverted", "the plugin did not build or its tests failed"
        self.bench.load(jar)
        revision = self.git("rev-parse", "--short", "HEAD") + "+change" + str(turn)

        before = {course: self.state.courses.get(course, False) for course in group.courses}
        own = self.bench.play_courses(list(group.courses), revision, f"change{turn}-own")
        self.count(own)
        if group.courses and sum(own.values()) <= sum(before.values()):
            return "reverted", (f"its own courses did not get better: {sum(before.values())} to "
                                f"{sum(own.values())} of {len(group.courses)} pass")
        every = self.bench.play_courses(None, revision, f"change{turn}-courses")
        self.count(every)
        broken = broken_courses(self.state.courses, every)
        if broken:
            return "reverted", f"courses that passed now fail: {', '.join(broken)}"
        verdicts = self.bench.suite(self.settings.quick, revision, f"change{turn}-quick")
        self.count_trips(verdicts)
        sectors = sector_scores(verdicts)
        worse = worse_sectors(self.state.sectors, sectors, self.state.noise)
        if worse:
            return "reverted", f"sectors got worse: {', '.join(worse)} ({describe(self.state.sectors, sectors)})"
        if not group.courses and sum(passed for passed, _ in sectors.values()) <= \
                sum(passed for passed, _ in self.state.sectors.values()):
            return "reverted", "no course to check it on, and the quick suite did not get better"
        self.state.courses, self.state.sectors = every, sectors
        return "kept", (f"own courses {sum(before.values())} to {sum(own.values())} of {len(group.courses)}; "
                        f"courses {sum(every.values())} of {len(every)}; quick suite {describe(sectors, sectors)}")

    def held_out_check(self) -> None:
        verdicts = self.bench.suite(self.settings.held_out, self.git("rev-parse", "--short", "HEAD"),
                                  f"held-out-{self.state.kept}")
        self.count_trips(verdicts)
        scores = sector_scores(verdicts)
        worse = worse_sectors(self.state.held_out, scores, self.state.noise) if self.state.held_out else []
        if worse and self.state.last_good:
            self.say(f"Held-out seeds got worse in {', '.join(worse)}: back to {self.state.last_good}")
            self.git("reset", "-q", "--hard", self.state.last_good)
            jar = self.bench.build(self.settings.worktree)
            if jar is not None:
                self.bench.load(jar)
            return
        self.state.held_out = scores
        self.state.last_good = self.git("rev-parse", "HEAD")

    def control(self) -> None:
        """The unchanged build again, to learn how much each sector moves by chance."""
        verdicts = self.bench.suite(self.settings.quick, self.git("rev-parse", "--short", "HEAD"),
                                  f"control-{self.state.turn}")
        self.count_trips(verdicts)
        self.state.noise = control_noise(self.state.sectors, sector_scores(verdicts), self.state.noise)

    def baseline(self) -> None:
        """Where the branch stands before the first change: every course, the quick suite, the held-out seeds."""
        self.worktree()
        jar = self.bench.build(self.settings.worktree)
        if jar is None:
            raise SystemExit(f"The plugin on {self.settings.branch} does not build.")
        self.bench.load(jar)
        revision = self.git("rev-parse", "--short", "HEAD")
        self.state.courses = self.bench.play_courses(None, revision, "baseline-courses")
        verdicts = self.bench.suite(self.settings.quick, revision, "baseline-quick", judge=True)
        self.state.sectors = sector_scores(verdicts)
        held = self.bench.suite(self.settings.held_out, revision, "baseline-held-out")
        self.state.held_out = sector_scores(held)
        self.state.last_good = self.git("rev-parse", "HEAD")
        self.count(self.state.courses)
        self.count_trips(verdicts + held)
        self.state.dollars += self.bench.take_spent()
        self.state.save()

    def count(self, played: dict[str, bool]) -> None:
        self.state.trips += len(played)

    def count_trips(self, verdicts: list[dict]) -> None:
        self.state.trips += len(verdicts)
        self.state.dollars += sum(verdict.get("model_cost") or 0 for verdict in verdicts)

    def say(self, text: str) -> None:
        print(f"[loop] {text}", flush=True)


def describe(before: dict[str, list[int]], after: dict[str, list[int]]) -> str:
    return ", ".join(f"{sector} {before.get(sector, [0, 0])[0]} to {after[sector][0]} of {after[sector][1]}"
                     for sector in sorted(after))


class Bench:
    """What the loop runs on: builds in the worktree, loads the jar, plays courses and suites, grades them."""

    def __init__(self, lab, out: Path, restart: str | None = None):
        import long_tasks as lt
        from lab import courses, critic, grade, judge, runner, scenes
        self.lt, self.courses, self.critic, self.grade, self.runner, self.scenes = lt, courses, critic, grade, runner, scenes
        self.lab = lab
        self.out = out
        self.restart = restart or os.environ.get("LAB_RESTART")
        self.judge = judge.Judge(out.parent / "judge-cache.json")
        self.taxonomy = Taxonomy.load()
        self.last_run: Path | None = None
        self.judged_run: Path | None = None
        self.spent_before = 0.0

    def build(self, worktree: Path) -> Path | None:
        env = os.environ | {"JAVA_HOME": str(self.lt.jdk_home())}
        done = subprocess.run(["./gradlew", "build", "-q", "--no-daemon"], cwd=worktree / "server", env=env,
                              capture_output=True, text=True)
        if done.returncode != 0:
            return None
        jars = [jar for jar in (worktree / "server" / "build" / "libs").glob("minegoon-*.jar")
                if not jar.stem.endswith(("-sources", "-javadoc", "-plain"))]
        return max(jars, key=lambda jar: jar.stat().st_mtime) if jars else None

    def load(self, jar: Path) -> None:
        """The jar into the lab server, which restarts: LAB_RESTART <jar> without Docker, the suite server with."""
        if self.lt.BARE:
            if not self.restart:
                raise SystemExit("Without Docker the loop needs LAB_RESTART, a command that restarts the lab "
                                 "server with the jar it is given.")
            subprocess.run([*shlex.split(self.restart), str(jar)], check=True)
        else:
            self.lt.stop_started()
        self.lab = self.runner.open_lab(None if self.lt.BARE else jar)
        for lane in self.lab.lanes:
            lane.fresh = False

    def play_courses(self, ids: list[str] | None, revision: str, name: str) -> dict[str, bool]:
        every = self.courses.load_all()
        picked = [course for course in every if ids is None or course.id in ids]
        if not picked:
            return {}
        records = self.courses.suite(picked, self.lab, self.run_dir(name), revision)
        return {record["scenario"]: bool(record.get("passed")) for record in records}

    def suite(self, spec: dict, revision: str, name: str, judge: bool = False) -> list[dict]:
        every = self.scenes.load_all()
        chosen = [scenario for scenario in every if not spec.get("scenarios") or scenario.id in spec["scenarios"]]
        for seed in spec["seeds"]:
            self.lt.ensure_template(None if self.lt.BARE else self.lt.plugin_jar(), seed)
        jobs = self.runner.plan(chosen, spec["seeds"], spec.get("repeats", 1))
        out = self.run_dir(name)
        self.runner.run(jobs, self.lab, out, revision)
        self.last_run = out
        verdicts = self.grade.grade(out, self.judge if judge and self.judge.enabled else None)
        if judge:
            self.judged_run = out
        return verdicts

    def judge_last(self) -> None:
        if self.last_run and self.judge.enabled:
            self.grade.grade(self.last_run, self.judge)
            self.judged_run = self.last_run

    def take_spent(self) -> float:
        spent, self.spent_before = self.judge.spent - self.spent_before, self.judge.spent
        return spent

    def latest_verdicts(self) -> list[tuple[Path, dict]]:
        if not self.judged_run or not (self.judged_run / "verdicts.json").exists():
            return []
        return [(self.judged_run, verdict) for verdict in json.loads((self.judged_run / "verdicts.json").read_text())]

    def failing_courses(self, passed: dict[str, bool]) -> list[dict]:
        out = []
        for path in sorted(self.courses.COURSES.glob("*.yaml")):
            raw = yaml.safe_load(path.read_text())
            if not passed.get(raw["id"], False):
                out.append(raw)
        return out

    def run_dir(self, name: str) -> Path:
        path = self.out / name
        path.mkdir(parents=True, exist_ok=True)
        return path
