#!/usr/bin/env python3
"""Read server/src/main/resources/route-plans.yml for lab harness caps.

  python3 scripts/route_plans.py list
  python3 scripts/route_plans.py table
  python3 scripts/route_plans.py show <route_id> [step_index]

Harness should use timeout_seconds as the trip cap (sum of step caps when running a full route chain).
"""

from __future__ import annotations

import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[1]
PLANS = ROOT / "server/src/main/resources/route-plans.yml"


def load() -> dict:
    return yaml.safe_load(PLANS.read_text())


def routes(data: dict) -> dict:
    return data.get("routes") or {}


def state_summary(state: dict) -> str:
    if not state:
        return "(none)"
    items = state.get("items") or []
    pos = (state.get("position") or {}).get("at", "spawn")
    dim = state.get("dimension", "overworld")
    if items:
        brief = ", ".join(f"{i.get('count', 1)} {i.get('id')}" for i in items[:4])
        if len(items) > 4:
            brief += f", +{len(items) - 4} stacks"
    else:
        brief = "empty inv"
    return f"{dim} @ {pos}; {brief}"


def table() -> None:
    data = load()
    rows = []
    for rid in sorted(routes(data)):
        route = routes(data)[rid]
        steps = route.get("steps") or []
        if not steps:
            rows.append((rid, "-", state_summary(route.get("state")), route["estimate_seconds"], route["timeout_seconds"]))
            continue
        for i, step in enumerate(steps):
            name = f"{rid} / {i + 1}: {step['title']}"
            rows.append(
                (name, step["done"], state_summary(step.get("state")), step["estimate_seconds"], step["timeout_seconds"])
            )
    print("| Task / step | Done | Start (summary) | Est (s) | Cap (s) |")
    print("|---|---|---|---:|---:|")
    for name, done, start, est, cap in rows:
        print(f"| {name} | {done} | {start} | {est} | {cap} |")


def main() -> None:
    if len(sys.argv) < 2 or sys.argv[1] == "list":
        for rid in sorted(routes(load())):
            r = routes(load())[rid]
            print(f"{rid}: est={r['estimate_seconds']}s cap={r['timeout_seconds']}s — {r.get('summary', '')[:70]}")
        return
    if sys.argv[1] == "table":
        table()
        return
    if sys.argv[1] == "show" and len(sys.argv) >= 3:
        rid = sys.argv[2]
        idx = int(sys.argv[3]) if len(sys.argv) > 3 else 0
        print(yaml.safe_dump({"route": rid, "step": routes(load())[rid]["steps"][idx]}, sort_keys=False))
        return
    sys.exit("usage: list | table | show <route> [step]")


if __name__ == "__main__":
    main()