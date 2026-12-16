#!/usr/bin/env python3
"""Per-task testing: full tasks and isolated plan steps with visual review.

    task_tests.py list
    task_tests.py validate
    task_tests.py quick
    task_tests.py export
    task_tests.py rebuild-index
    task_tests.py <pass-id> [task,task,...] [--mode step] [--step STEP_ID] [--repeats N]

Default: isolated plan steps only (short timeouts, hard cap per step). Full end-to-end runs
(e.g. Ender Dragon) are not wired yet — see harness/task-plans/README.md.
"""
from __future__ import annotations

import atexit
import os
import subprocess
import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import long_tasks as lt
from task_testing.caps import (
    ABSOLUTE_MAX_STEP_SEC,
    FULL_HARD_CAP,
    TIMEOUT_MULTIPLIER,
    catalog_estimate_notes,
    catalog_full_cap_notes,
    catalog_violations,
)
from task_testing.estimate_drift import calibration_notes
from task_testing.caps import step_enforced_cap, step_generous_cap
from task_testing.plans import list_task_ids
from task_testing.route_tasks import load_task_plans
from task_testing.plans_gate import require_fix_loop_allowed, validate_note
from task_testing.runner import REPEATS, run_pass
from task_testing.progress_store import export_dashboard, rebuild_sqlite_from_jsonl, write_committed_summary
from task_testing.stack import apply_full_stack_defaults

_FULL_E2E_HELP = (
    "Full end-to-end task runs are not enabled yet (no Ender Dragon / long --full passes). "
    "Use default step mode only. To add them later: harness/task-plans/README.md "
    "(section Future: full end-to-end runs)."
)


def _reject_full_e2e(mode: str) -> None:
    if mode != "step":
        print(_FULL_E2E_HELP, file=sys.stderr)
        sys.exit(2)


def _parse_flags(argv: list[str]) -> tuple[list[str], dict]:
    flags: dict = {}
    bare: list[str] = []
    index = 0
    while index < len(argv):
        token = argv[index]
        if token == "--mode" and index + 1 < len(argv):
            flags["mode"] = argv[index + 1]
            index += 2
        elif token == "--step" and index + 1 < len(argv):
            flags["step_id"] = argv[index + 1]
            index += 2
        elif token == "--repeats" and index + 1 < len(argv):
            flags["repeats"] = int(argv[index + 1])
            index += 2
        elif token == "--group" and index + 1 < len(argv):
            flags["group"] = argv[index + 1]
            index += 2
        elif token == "--all":
            flags["all"] = True
            index += 1
        elif token == "--full":
            flags["mode"] = "full"
            index += 1
        else:
            bare.append(token)
            index += 1
    return bare, flags


def main() -> None:
    argv = sys.argv[1:]
    bare, flags = _parse_flags(argv)
    if bare and bare[0] in ("list", "validate", "quick", "export", "rebuild-index", "document-pass"):
        command = bare[0]
    else:
        command = "run"

    profiles, plans = load_task_plans()
    del profiles

    if command == "list":
        group_filter = flags.get("group")
        show_all = flags.get("all", False)
        for task_id in sorted(plans):
            plan = plans[task_id]
            if not plan.enabled and not show_all:
                continue
            if group_filter and plan.group != group_filter:
                continue
            steps = ", ".join(step.id for step in plan.steps) or "-"
            cap = ""
            if plan.steps:
                step0 = plan.steps[0]
                act = f" activity={step0.activity}" if step0.activity else ""
                gen = step_generous_cap(step0.expected_sec)
                enf = step_enforced_cap(step0.expected_sec, task_id=task_id, step_id=step0.id)
                cap = f"  est={step0.expected_sec}s cap={enf}s (gen={gen}s){act}"
            enabled = "" if plan.enabled else "  (disabled)"
            defer = f"  defer={plan.defer}" if plan.defer else ""
            group = f"  group={plan.group}" if plan.group else ""
            print(f"{task_id}{enabled}{defer}{group}  profile={plan.profile.name}{cap}  steps=[{steps}]")
        return

    if command == "validate":
        list_task_ids(plans, None)
        violations = catalog_violations(plans)
        if violations:
            print("Catalog timeouts exceed per-step hard caps:", file=sys.stderr)
            for line in violations:
                print(f"  - {line}", file=sys.stderr)
            sys.exit(1)
        for note in catalog_estimate_notes(plans):
            print(f"note: {note}")
        for note in catalog_full_cap_notes(plans):
            print(f"note: {note}")
        for note in calibration_notes():
            print(f"estimate: {note}")
        gate = validate_note()
        if gate:
            print(f"note: {gate}")
        print(
            f"Catalog OK ({len(plans)} tasks). Step caps: expected_sec × {TIMEOUT_MULTIPLIER}, "
            f"max {ABSOLUTE_MAX_STEP_SEC}s; full max {FULL_HARD_CAP}s"
        )
        return

    if command == "export":
        path = export_dashboard()
        summary = write_committed_summary()
        print(f"Wrote {path}")
        print(f"Updated {summary}")
        return

    if command == "rebuild-index":
        count = rebuild_sqlite_from_jsonl()
        write_committed_summary()
        print(f"Rebuilt progress.sqlite from {count} JSONL rows")
        return

    if command == "document-pass":
        pass_id = bare[1] if len(bare) > 1 else None
        if not pass_id:
            sys.exit("Usage: task_tests.py document-pass <pass-id>")
        from task_testing.fix_loop import append_pass_documentation, load_records

        records = load_records(pass_id)
        revision = lt.git_rev()
        path = append_pass_documentation(
            pass_id=pass_id,
            revision=revision,
            records=records,
            changes_applied=os.environ.get("FIX_LOOP_CHANGES", ""),
            run_result=os.environ.get("FIX_LOOP_RESULT", "documented"),
            runner=os.environ.get("FIX_LOOP_RUNNER", "manual"),
        )
        print(f"Updated {path}")
        return

    if command in ("run", "quick"):
        require_fix_loop_allowed()

    violations = catalog_violations(plans)
    if violations and command in ("run", "quick"):
        print("Catalog timeouts exceed per-step hard caps:", file=sys.stderr)
        for line in violations:
            print(f"  - {line}", file=sys.stderr)
        sys.exit(1)

    if command == "quick":
        pass_id = os.environ.get("TASK_PASS_ID") or "quick"
        apply_full_stack_defaults()
        os.environ["TASK_TEST_REPEATS"] = "1"
        task_ids = ["suite_stone_pickaxe__0", "suite_bread__0"]
        mode = "step"
        step_id = None
    else:
        pass_id = bare[0] if bare else "1"
        only = set(bare[1].split(",")) if len(bare) > 1 else None
        group = flags.get("group")
        task_ids = list_task_ids(plans, only, group=group)
        if group and not task_ids:
            sys.exit(f"No enabled tasks in group {group!r} (enable in catalog.yaml or drop --group)")
        mode = flags.get("mode", "step")
        _reject_full_e2e(mode)
        step_id = flags.get("step_id")
        if flags.get("repeats"):
            os.environ["TASK_TEST_REPEATS"] = str(flags["repeats"])

    def docker_ok() -> bool:
        try:
            return subprocess.run(["docker", "info"], capture_output=True).returncode == 0
        except FileNotFoundError:
            return False

    if command != "quick" and not docker_ok():
        sys.exit("Docker is required for task_tests run. Use: task_tests.py validate")

    if command == "quick" and not docker_ok():
        print("Docker not available; catalog validate only.")
        return

    apply_full_stack_defaults()
    lt.take_lock()
    atexit.register(lt.release_lock)
    jar = lt.build()
    if lt.stop_practice():
        atexit.register(lt.start_practice)
    atexit.register(lt.stop_started)
    for name in ("minegoon-lab-a", "minegoon-lab-b", "minegoon-lab-c", lt.CONTAINER, "minegoon-lab-template"):
        subprocess.run(["docker", "stop", name], capture_output=True)

    repeats = int(os.environ.get("TASK_TEST_REPEATS", os.environ.get("REPEATS", "3")))
    lt.say(f"Task pass {pass_id}: {len(task_ids)} tasks, mode={mode}, repeats={repeats}")
    lt.ensure_template(jar)  # agents-1: fresh checkout has no infra/lab/template yet
    records = run_pass(
        pass_id=str(pass_id),
        task_ids=task_ids,
        plans=plans,
        mode=mode,
        step_filter=step_id,
        jar=jar,
    )
    cost = sum((row.get("visual_review") or {}).get("cost_usd", 0) for row in records)
    lt.say(f"Done. {len(records)} trips. Vision ${cost:.4f}. See scripts/results/task-tests/pass-{pass_id}/")


if __name__ == "__main__":
    main()