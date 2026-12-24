from __future__ import annotations

import os
import sys
import time
from pathlib import Path
from typing import Any

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import long_tasks as lt
from task_testing.analyze import first_wrong, top_waster
from task_testing.caps import isolate_timeout_seconds, step_hard_cap
from task_testing.failure_memory import ensure_harness_db, export_counts, merge_harness_into_lane, record_from_trip
from task_testing.history import pass_dir
from task_testing.plans import StepPlan, TaskPlan, WorldProfile
from task_testing.route_tasks import load_task_plans
from task_testing.progress_store import append_trip, export_dashboard, write_committed_summary
from task_testing.report import write_history_dashboard, write_pass_report
from task_testing.stack import apply_full_stack_defaults, warn_if_vision_unavailable
from task_testing.goal_check import done_spec_problem, inventory_goal_problem
from task_testing.trip_setup_runner import apply_trip_setup, sync_trip_setup_position


def test_repeats() -> int:
    return int(os.environ.get("TASK_TEST_REPEATS", os.environ.get("REPEATS", "3")))


def _spot(iso_spot: str, repeat: int) -> tuple[int, int]:
    if iso_spot == "skills":
        return lt.SPOTS[(repeat - 1) % len(lt.SPOTS)]
    return lt.SPAWN


def task_from_spec(
    task_id: str,
    spec: dict[str, Any],
    *,
    mode: str,
    step: StepPlan | None = None,
) -> lt.Task:
    if mode == "step" and step is not None:
        timeout, expected, hard = isolate_timeout_seconds(step, spec, task_id=task_id)
        catalog = int(spec["timeout"]) if spec.get("timeout") is not None else hard
        if catalog > hard:
            lt.say(
                f"[task-tests] {task_id}: isolate timeout {catalog}s > hard cap {hard}s "
                f"(estimate {expected}s × multiplier) — running {timeout}s"
            )
    else:
        plan_timeout = int(spec["timeout"])
        timeout = min(plan_timeout, step_hard_cap(float(spec.get("expected_sec", 60))))
        expected, hard = int(spec.get("expected_sec", 60)), step_hard_cap(float(spec.get("expected_sec", 60)))
    item = str(spec["item"])
    count = int(spec["count"])
    impossible = bool(spec.get("impossible"))
    check = None
    if mode == "step":

        done_spec = spec.get("done_spec")

        def _check(record: dict) -> str:
            if done_spec and not impossible:
                return done_spec_problem(done_spec, record)
            problem = inventory_goal_problem(item=item, count=count, impossible=impossible, record=record)
            if problem.startswith("outcome timeout") and not impossible:
                # The step timed out, but the helper may already hold the goal items
                # (fix-loop-2b white_bed__0 ended holding 3/3 white_wool).
                if not inventory_goal_problem(item=item, count=count, impossible=False,
                                              record={**record, "outcome": "done"}):
                    return ""
            return problem

        check = _check
    done_spec = spec.get("done_spec")
    harness_verify = spec.get("harness_verify")
    if not harness_verify and isinstance(done_spec, dict) and done_spec.get("kind") == "harness_check":
        harness_verify = str(done_spec.get("id", ""))
    return lt.Task(
        id=task_id,
        count=count,
        item=item,
        timeout=timeout,
        kit=tuple(spec.get("kit") or ()),
        impossible=impossible,
        said=spec.get("said"),
        harness_verify=harness_verify or None,
        check=check,
    )


def apply_end_policy(data: Path, profile: WorldProfile) -> None:
    if profile.allow_end:
        return
    lt.disable_end(data / "bukkit.yml")


def boot_lab(jar: Path, profile: WorldProfile, container: str = lt.CONTAINER) -> Path:
    if lt.STARTED:
        lt.say(f"Stopping previous lab server before switching world profile")
        lt.stop_started()
        lt.STARTED.clear()
    data = lt.LAB / container
    lt.say(f"Preparing {container} ({profile.name})")
    carried = lt.carry_over(data) if data.exists() else {}
    lt.copy_data(lt.TEMPLATE, data)
    lt.wipe_world(data)
    for lane_name in lt.LANES:
        lt.copy_lane(lt.TEMPLATE / "world", data / lane_name)
    lt.wipe_plugin_state(data)
    lt.restore(data, carried)
    lt.install_jar(data, jar)
    lt.sync_lab_config(data / "plugins" / "Minegoon" / "config.yml")
    apply_end_policy(data, profile)
    (data / ".ready").unlink(missing_ok=True)
    env = profile.compose_env()
    lt.STARTED.clear()
    lt.STARTED.append((container, data, env))
    lt.start_server(container, data, env, recreate=True)
    lt.wait_lanes(300)
    ensure_harness_db()
    warn_if_vision_unavailable(data, lt.say)
    merge_harness_into_lane(lt.state_dir(data, lt.LANES[0]))
    lt.say(f"Failure index: {export_counts()} harness entries merged into lane memory")
    return data


def _bad_setup_record(
    *,
    lane: lt.Lane,
    task: lt.Task,
    repeat: int,
    spot: tuple[int, int],
    revision: str,
    reason: str,
    plan: TaskPlan,
    mode: str,
    step: StepPlan | None,
    pass_id: str,
) -> dict:
    return {
        "iteration_rev": revision,
        "task": task.id,
        "item": task.item,
        "count": task.count,
        "repeat": repeat,
        "spot": spot,
        "worker": lane.name,
        "outcome": "setup_error",
        "success": False,
        "seconds": 0,
        "deaths": 0,
        "model_calls": 0,
        "reason": reason,
        "inventory": lt.inventory(lane.helper),
        "events": [{"kind": "setup_error", "detail": reason}],
        "samples": [],
        "task_id": plan.id,
        "mode": mode,
        "step_id": step.id if step else None,
        "pass_id": pass_id,
        "first_wrong": "setup_error",
        "top_waster": reason[:160],
        "step_slow": False,
        "step_timings": [],
        "hard_cap_sec": step_hard_cap(step.expected_sec) if step else None,
        "estimated_sec": step.expected_sec if step else None,
        "plan_timeout_sec": int((step.isolate or {}).get("timeout", 0) if step else 0),
        "timeout_enforced_sec": 0,
        "plan_exceeds_cap": False,
    }


def run_trip(
    *,
    lane: lt.Lane,
    task: lt.Task,
    repeat: int,
    spot: tuple[int, int],
    out: Path,
    revision: str,
    plan: TaskPlan,
    mode: str,
    step: StepPlan | None,
    pass_id: str,
) -> dict:
    setup_ok = True
    setup_reason = ""
    if step and step.isolate:
        setup_ok, setup_reason = apply_trip_setup(lane, step.isolate, spot, lt)
    if setup_ok and step and step.isolate.get("course"):
        try:
            lt.carve(lane, str(step.isolate["course"]))
            sync_trip_setup_position(lane, lt)
        except RuntimeError as error:
            setup_ok = False
            setup_reason = str(error)
    if not setup_ok:
        enriched = _bad_setup_record(
            lane=lane,
            task=task,
            repeat=repeat,
            spot=spot,
            revision=revision,
            reason=setup_reason,
            plan=plan,
            mode=mode,
            step=step,
            pass_id=pass_id,
        )
        record_from_trip(enriched, task_id=plan.id, step_id=step.id if step else None)
        append_trip(enriched, out=out, pass_id=pass_id)
        return enriched
    merge_harness_into_lane(lt.state_dir(lane.data, lane.name))
    started = time.time()
    record = lt.run_one(lane, task, repeat, spot, out, revision, prepared=bool(step and step.isolate))
    if step and step.isolate:
        enforced, estimated, hard = isolate_timeout_seconds(step, step.isolate, task_id=plan.id)
        catalog_timeout = int(step.isolate.get("timeout") or enforced)
    else:
        enforced, estimated, hard = 0, None, None
        catalog_timeout = 0
    seconds = record.get("seconds") or 0
    duration_ratio = (seconds / estimated) if estimated and estimated > 0 else None
    enriched = {
        **record,
        "task_id": plan.id,
        "mode": mode,
        "step_id": step.id if step else None,
        "pass_id": pass_id,
        "expected_sec": estimated,
        "estimated_sec": estimated,
        "activity": step.activity if step else None,
        "expected_trip_sec": plan.full.get("expected_sec") if plan.full else None,
        "step_timings": [],
        "first_wrong": first_wrong(record),
        "top_waster": top_waster(record),
        "step_slow": bool(duration_ratio and duration_ratio > 3),
        "duration_vs_estimate": round(duration_ratio, 2) if duration_ratio is not None else None,
        "hard_cap_sec": hard,
        "plan_timeout_sec": catalog_timeout,
        "timeout_enforced_sec": enforced,
        "plan_exceeds_cap": catalog_timeout > hard if hard else False,
    }
    record_from_trip(enriched, task_id=plan.id, step_id=step.id if step else None)
    merge_harness_into_lane(lt.state_dir(lane.data, lane.name))
    append_trip(enriched, out=out, pass_id=pass_id)
    return enriched


def run_pass(
    *,
    pass_id: str,
    task_ids: list[str],
    plans: dict[str, TaskPlan],
    mode: str,
    step_filter: str | None,
    jar: Path,
) -> list[dict]:
    apply_full_stack_defaults()
    out = pass_dir(pass_id)
    revision = lt.git_rev()
    records: list[dict] = []
    by_profile: dict[str, list[str]] = {}
    for task_id in task_ids:
        by_profile.setdefault(plans[task_id].profile.name, []).append(task_id)

    for profile_name, ids in by_profile.items():
        profile = plans[ids[0]].profile
        data = boot_lab(jar, profile)
        lane = lt.Lane(lt.LANES[0], lt.helper_name(lt.LANES[0]), data, [])
        lane_trip_index = 0
        for task_id in ids:
            plan = plans[task_id]
            task_out = out / task_id
            task_out.mkdir(parents=True, exist_ok=True)
            if lane_trip_index > 0:
                lt.put_world_back(lane)
            lane_trip_index += 1
            if not plan.steps:
                lt.say(f"[task-tests] {task_id}: no plan steps — skip (add steps in catalog.yaml)")
                continue
            steps = [s for s in plan.steps if step_filter in (None, s.id)]
            if step_filter and not steps:
                continue
            for step in steps:
                iso = step.isolate
                if not iso:
                    continue
                step_task = task_from_spec(f"{task_id}:{step.id}", iso, mode="step", step=step)
                repeats = test_repeats()
                for repeat in range(1, repeats + 1):
                    lt.say(f"[task-tests] {task_id} step {step.id} r{repeat}/{repeats}")
                    if repeat > 1:
                        lt.put_world_back(lane)
                    record = run_trip(
                        lane=lane,
                        task=step_task,
                        repeat=repeat,
                        spot=_spot(str(iso.get("spot", "spawn")), repeat),
                        out=task_out / "steps" / step.id,
                        revision=revision,
                        plan=plan,
                        mode="step",
                        step=step,
                        pass_id=pass_id,
                    )
                    records.append(record)
    write_pass_report(out, pass_id=pass_id, records=records)
    from visual_review.premium_judge import run_pass_judge

    boot_data = lt.LAB / lt.CONTAINER
    premium = run_pass_judge(records=records, pass_dir=out, data_dir=boot_data, say=lt.say)
    if premium.get("judgments"):
        import json

        (out / "records.json").write_text(json.dumps(records, indent=2) + "\n")
        # report.md was written before the judge ran, so its premium spend read $0.
        write_pass_report(out, pass_id=pass_id, records=records)
    from task_testing.fix_loop import append_pass_documentation

    append_pass_documentation(
        pass_id=str(pass_id),
        revision=revision,
        records=records,
        changes_applied=os.environ.get("FIX_LOOP_CHANGES", ""),
        run_result="completed",
        runner=os.environ.get("FIX_LOOP_RUNNER", "task-tests"),
    )
    write_history_dashboard()
    write_committed_summary()
    export_path = export_dashboard()
    lt.say(f"Progress export: {export_path}")
    return records