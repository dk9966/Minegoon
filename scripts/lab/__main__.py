"""The test loop's command line. Run from scripts/: python3 -m lab <command>, or scripts/test-loop.sh.

    show <trace> [out]                 text story and pictures of one trace
    check                              load every scenario and base, and say what is wrong
    coverage                           catalog tasks with and without scenarios, by sector
    sites [scenario...] [--seed s] [--variants]
                                       find and cache sites for scenarios
    run [scenario...] [--seed s] [--repeats n] [--variants] [--name dir]
                                       run scenarios and write records and traces
    grade <run dir...> [--judge]       verdicts, pages and a report for each run
    calibrate <run dir...>             set lab/limits.yaml from the good trips of graded runs
    labels <run dir...>                add flagged moments to the user's label sheet
    trust                              compare the judge with the user's labels
    keep <run dir...>                  keep the snaps of failed trips as courses in lab/courses
    courses [course...] [--kept] [--name dir]
                                       play courses and say which pass
    loop [--turns n] [--baseline]      the automatic fix loop on its own branch (lab/loop.yaml)
    fleet [scenario...] [--seed s] [--repeats n] [--variants] [--name dir] [--judge] [--dry]
                                       a suite across the machines in lab/fleet.yaml, graded as one run

With LAB_RCON=host:port:password and LAB_DATA=<server folder>, the lab is a
Paper server already running outside Docker. Otherwise the Docker suite
server is built and started, as scripts/long-tasks.sh does.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path

import yaml

from lab import critic, grade as grading, labels as labelling, render, scenes, trace
from lab.judge import Judge

RESULTS = Path(__file__).resolve().parent.parent / "results" / "test-loop"


def show(args: argparse.Namespace) -> None:
    trip = trace.load(args.trace)
    print("\n".join(render.story(trip)))
    out = Path(args.out) if args.out else Path(args.trace).parent
    for path in render.write(trip, out):
        print(f"wrote {path}")


def check(args: argparse.Namespace) -> None:
    found = scenes.load_all()
    print(f"{len(found)} scenarios load: " + ", ".join(scenario.id for scenario in found))


def coverage(args: argparse.Namespace) -> None:
    tasks = yaml.safe_load((scenes.DATA / "catalog.yaml").read_text())["tasks"]
    gaps = yaml.safe_load((scenes.DATA / "gaps.yaml").read_text())["gaps"]
    covered: dict[str, list[str]] = {}
    for scenario in scenes.load_all(variants=True):
        covered.setdefault(scenario.catalog, []).append(scenario.id)
    print("| sector | tasks | with tools | with scenarios | variants | waiting on the lab | missing tools |")
    print("|---|---|---|---|---|---|---|")
    for sector in scenes.SECTORS:
        mine = [task for task in tasks if task["sector"] == sector]
        tools = [task for task in mine if task["hands"] == "tools"]
        with_scenes = [task for task in tools if task["id"] in covered]
        variants = sum(sum("~" in name for name in covered.get(task["id"], [])) for task in mine)
        waiting = [task for task in tools if task["id"] not in covered]
        print(f"| {sector} | {len(mine)} | {len(tools)} | {len(with_scenes)} | {variants} | {len(waiting)} | "
              f"{len(mine) - len(tools)} |")
    unexplained = [task["id"] for task in tasks if task["hands"] == "tools" and task["id"] not in covered
                   and task["id"] not in gaps]
    print("\nWaiting on the lab:")
    for task in tasks:
        if task["hands"] == "tools" and task["id"] not in covered:
            print(f"- {task['id']}: {gaps.get(task['id'], 'no scenario and no reason in lab/gaps.yaml')}")
    print("\nMissing tools (the helper has no way to do these yet):")
    for hands in ("pieces", "later"):
        names = [task["id"] for task in tasks if task["hands"] == hands]
        print(f"- {hands} ({len(names)}): {', '.join(names)}")
    if unexplained:
        raise SystemExit(f"{len(unexplained)} tasks have tools but neither a scenario nor a gap: "
                         + ", ".join(unexplained))


def chosen(names: list[str], variants: bool = False) -> list[scenes.Scenario]:
    every = scenes.load_all(variants=variants)
    if not names:
        return every
    known = {scenario.id: scenario for scenario in every}
    missing = [name for name in names if name not in known]
    if missing:
        raise SystemExit(f"No scenario named {', '.join(missing)}.")
    return [known[name] for name in names]


def lab_server():
    import long_tasks as lt
    from lab import runner
    jar = None if lt.BARE else lt.build()
    if jar is not None:
        import atexit
        lt.take_lock()
        atexit.register(lt.release_lock)
        atexit.register(lt.stop_started)
        lt.ensure_template(jar)
    return lt, runner, runner.open_lab(jar), jar


def sites(args: argparse.Namespace) -> None:
    lt, runner, lab, jar = lab_server()
    for scenario in chosen(args.scenarios, args.variants):
        for seed in args.seed or scenario.seeds:
            lt.ensure_template(jar, seed)
            found = runner.find_sites(lab.lanes[0], scenario, seed)
            for site in found:
                print(f"{scenario.id} {seed} {site['at']} {site['counts']} "
                      f"{'solvable' if site['solvable'] else 'NO ROUTE'} best {site.get('best_ticks')} ticks")


def run(args: argparse.Namespace) -> None:
    lt, runner, lab, jar = lab_server()
    chosen_scenarios = chosen(args.scenarios, args.variants)
    jobs = runner.plan(chosen_scenarios, args.seed, args.repeats)
    for seed in sorted({job.seed for job in jobs}):
        lt.ensure_template(jar, seed)
    out = runner.output_dir(args.name or time.strftime("run-%Y%m%d-%H%M%S"))
    lt.say(f"{len(jobs)} trips on {len(lab.lanes)} lanes, written to {out}")
    records = runner.run(jobs, lab, out, lt.git_rev())
    met = sum(1 for record in records if record.get("probe_met"))
    lt.say(f"{met} of {len(records)} trips met their probe. Records are in {out}")


def run_dirs(names: list[str]) -> list[Path]:
    dirs = [Path(name) if Path(name).is_dir() else RESULTS / name for name in names]
    missing = [str(path) for path in dirs if not path.is_dir()]
    if missing:
        raise SystemExit(f"No run folder at {', '.join(missing)}.")
    return dirs


def judge() -> Judge:
    found = Judge(RESULTS / "judge-cache.json")
    if not found.enabled:
        raise SystemExit("The judge needs OPENROUTER_API_KEY.")
    return found


def grade(args: argparse.Namespace) -> None:
    reader = judge() if args.judge else None
    for run in run_dirs(args.runs):
        verdicts = grading.grade(run, reader)
        passed = sum(1 for verdict in verdicts if verdict["passed"])
        print(f"{run.name}: {passed} of {len(verdicts)} passed, report in {run / 'report.md'}")


def graded(runs: list[Path]) -> list[tuple[Path, dict]]:
    out = []
    for run in runs:
        if not (run / "verdicts.json").exists():
            grading.grade(run)
        out += [(run, verdict) for verdict in json.loads((run / "verdicts.json").read_text())]
    return out


def calibrate(args: argparse.Namespace) -> None:
    good = [verdict["metrics"] for _, verdict in graded(run_dirs(args.runs)) if verdict["passed"]]
    current = critic.load_limits()
    limits = critic.calibrate(good, current)
    text = critic.LIMITS.read_text()
    head = text[:text.index("limits:")]
    critic.LIMITS.write_text(head + yaml.safe_dump({"limits": limits}, sort_keys=False, default_flow_style=None))
    moved = [name for name in limits if limits[name] != current.get(name)]
    print(f"{len(good)} good trips; limits moved: {', '.join(moved) or 'none'}")


def labels(args: argparse.Namespace) -> None:
    added = labelling.sheet(graded(run_dirs(args.runs)))
    print(f"added {added} moments to {labelling.LABELS / 'labels.yaml'}")


def trust(args: argparse.Namespace) -> None:
    report = labelling.trust(judge())
    print(yaml.safe_dump({key: value for key, value in report.items() if key != "disagreements"}, sort_keys=False))


def keep(args: argparse.Namespace) -> None:
    from lab import courses
    for run, verdict in graded(run_dirs(args.runs)):
        for course_id in courses.keep(run, [verdict]):
            print(f"kept {course_id}")


def play_courses(args: argparse.Namespace) -> None:
    from lab import courses
    every = courses.load_all()
    picked = [course for course in every if (not args.courses or course.id in args.courses)
              and (course.kept or not args.kept)]
    if not picked:
        raise SystemExit("No course matches.")
    lt, runner, lab, jar = lab_server()
    for seed in sorted({course.seed for course in picked}):
        lt.ensure_template(jar, seed)
    out = runner.output_dir(args.name or time.strftime("courses-%Y%m%d-%H%M%S"))
    records = courses.suite(picked, lab, out, lt.git_rev())
    passed = sum(1 for record in records if record.get("passed"))
    lt.say(f"{passed} of {len(records)} courses passed. Records are in {out}")


def fix_loop(args: argparse.Namespace) -> None:
    from lab import loop
    settings = loop.Settings.load()
    state = loop.State.load()
    lt, runner, lab, jar = lab_server()
    bench = loop.Bench(lab, RESULTS / "loop")
    driver = loop.Loop(settings, state, bench)
    if args.baseline or not state.last_good:
        driver.baseline()
    for _ in range(args.turns):
        if not driver.turn():
            break


def fleet(args: argparse.Namespace) -> None:
    from lab import fleet as machines
    hosts, forward = machines.load()
    if not hosts:
        raise SystemExit("No machines in lab/fleet.yaml; infra/fleet/cloud-init.yaml sets one up.")
    picked = chosen(args.scenarios, args.variants)
    reader = judge() if args.judge and not args.dry else None
    out = RESULTS / (args.name or time.strftime("fleet-%Y%m%d-%H%M%S"))
    codes = machines.run(picked, hosts, forward, out, args.seed, args.repeats, args.dry)
    failed = [name for name, code in codes.items() if code]
    if failed:
        print(f"Machines that did not finish: {', '.join(failed)}")
    if not args.dry and out.is_dir():
        verdicts = grading.grade(out, reader)
        print(f"{sum(1 for verdict in verdicts if verdict['passed'])} of {len(verdicts)} passed; "
              f"report in {out / 'report.md'}")


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="lab", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)

    shown = commands.add_parser("show", help="story and pictures of one trace")
    shown.add_argument("trace")
    shown.add_argument("out", nargs="?")
    shown.set_defaults(run=show)

    commands.add_parser("check", help="load every scenario and base").set_defaults(run=check)
    commands.add_parser("coverage", help="the catalog against the scenarios").set_defaults(run=coverage)

    found = commands.add_parser("sites", help="find and cache sites")
    found.add_argument("scenarios", nargs="*")
    found.add_argument("--seed", action="append")
    found.add_argument("--variants", action="store_true", help="each scenario's variants too")
    found.set_defaults(run=sites)

    ran = commands.add_parser("run", help="run scenarios")
    ran.add_argument("scenarios", nargs="*")
    ran.add_argument("--seed", action="append")
    ran.add_argument("--repeats", type=int)
    ran.add_argument("--variants", action="store_true", help="each scenario's variants too")
    ran.add_argument("--name")
    ran.set_defaults(run=run)

    graded_runs = commands.add_parser("grade", help="grade run folders")
    graded_runs.add_argument("runs", nargs="+")
    graded_runs.add_argument("--judge", action="store_true", help="ask the model judge about flagged moments")
    graded_runs.set_defaults(run=grade)

    for name, handler, words in (("calibrate", calibrate, "set limits from good trips"),
                                 ("labels", labels, "add moments to the label sheet")):
        command = commands.add_parser(name, help=words)
        command.add_argument("runs", nargs="+")
        command.set_defaults(run=handler)

    commands.add_parser("trust", help="compare the judge with the user's labels").set_defaults(run=trust)

    kept = commands.add_parser("keep", help="keep failed trips' snaps as courses")
    kept.add_argument("runs", nargs="+")
    kept.set_defaults(run=keep)

    played = commands.add_parser("courses", help="play courses")
    played.add_argument("courses", nargs="*")
    played.add_argument("--kept", action="store_true", help="only courses kept from trips, not the built ones")
    played.add_argument("--name")
    played.set_defaults(run=play_courses)

    looped = commands.add_parser("loop", help="the automatic fix loop")
    looped.add_argument("--turns", type=int, default=1)
    looped.add_argument("--baseline", action="store_true", help="measure the branch again before the first turn")
    looped.set_defaults(run=fix_loop)

    spread = commands.add_parser("fleet", help="a suite across lab machines")
    spread.add_argument("scenarios", nargs="*")
    spread.add_argument("--seed", action="append")
    spread.add_argument("--repeats", type=int)
    spread.add_argument("--variants", action="store_true")
    spread.add_argument("--name")
    spread.add_argument("--judge", action="store_true", help="grade with the model judge too")
    spread.add_argument("--dry", action="store_true", help="say what each machine would run, and run nothing")
    spread.set_defaults(run=fleet)

    args = parser.parse_args(argv)
    args.run(args)


if __name__ == "__main__":
    main(sys.argv[1:])
