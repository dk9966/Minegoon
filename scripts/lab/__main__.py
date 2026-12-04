"""The test loop's command line. Run from scripts/: python3 -m lab <command>, or scripts/test-loop.sh.

    show <trace> [out]                 text story and pictures of one trace
    check                              load every scenario and base, and say what is wrong
    sites [scenario...] [--seed s]     find and cache sites for scenarios
    run [scenario...] [--seed s] [--repeats n] [--name dir]
                                       run scenarios and write records and traces
    grade <run dir...> [--judge]       verdicts, pages and a report for each run
    calibrate <run dir...>             set lab/limits.yaml from the good trips of graded runs
    labels <run dir...>                add flagged moments to the user's label sheet
    trust                              compare the judge with the user's labels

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


def chosen(names: list[str]) -> list[scenes.Scenario]:
    every = scenes.load_all()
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
    for scenario in chosen(args.scenarios):
        for seed in args.seed or scenario.seeds:
            lt.ensure_template(jar, seed)
            found = runner.find_sites(lab.lanes[0], scenario, seed)
            for site in found:
                print(f"{scenario.id} {seed} {site['at']} {site['counts']} "
                      f"{'solvable' if site['solvable'] else 'NO ROUTE'} best {site.get('best_ticks')} ticks")


def run(args: argparse.Namespace) -> None:
    lt, runner, lab, jar = lab_server()
    chosen_scenarios = chosen(args.scenarios)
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


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="lab", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)

    shown = commands.add_parser("show", help="story and pictures of one trace")
    shown.add_argument("trace")
    shown.add_argument("out", nargs="?")
    shown.set_defaults(run=show)

    commands.add_parser("check", help="load every scenario and base").set_defaults(run=check)

    found = commands.add_parser("sites", help="find and cache sites")
    found.add_argument("scenarios", nargs="*")
    found.add_argument("--seed", action="append")
    found.set_defaults(run=sites)

    ran = commands.add_parser("run", help="run scenarios")
    ran.add_argument("scenarios", nargs="*")
    ran.add_argument("--seed", action="append")
    ran.add_argument("--repeats", type=int)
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

    args = parser.parse_args(argv)
    args.run(args)


if __name__ == "__main__":
    main(sys.argv[1:])
