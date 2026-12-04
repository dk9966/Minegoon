"""The test loop's command line. Run from scripts/: python3 -m lab <command>, or scripts/test-loop.sh.

    show <trace> [out]        text story and pictures of one trace
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from lab import render, trace


def show(args: argparse.Namespace) -> None:
    trip = trace.load(args.trace)
    print("\n".join(render.story(trip)))
    out = Path(args.out) if args.out else Path(args.trace).parent
    for path in render.write(trip, out):
        print(f"wrote {path}")


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="lab", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    shown = commands.add_parser("show", help="story and pictures of one trace")
    shown.add_argument("trace")
    shown.add_argument("out", nargs="?")
    shown.set_defaults(run=show)
    args = parser.parse_args(argv)
    args.run(args)


if __name__ == "__main__":
    main(sys.argv[1:])
