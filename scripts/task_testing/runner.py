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
from task_testing.analyze import first_wrong, match_step_durations, top_waster
from task_testing.caps import STEP_HARD_CAP, bounded_timeout, cap_for_mode
from task_testing.failure_memory import ensure_harness_db, export_counts, merge_harness_into_lane, record_from_trip
from task_testing.history import pass_dir
from task_testing.plans import StepPlan, TaskPlan, WorldProfile
from task_testing.progress_store import append_trip, export_dashboard, write_committed_summary
from task_testing.report import write_history_dashboard, write_pass_report
from task_testing.stack import apply_full_stack_defaults, warn_if_vision_unavailable

REPEATS = int(os.environ.get("TASK_TEST_REPEATS", os.environ.get("REPEATS", "3")))


def _spot(iso_spot: str, repeat: int) -> tuple[int, int]:
    if iso_spot == "skills":
        return lt.SPOTS[(repeat - 1) % len(lt.SPOTS)]
    return lt.SPAWN


def task_from_spec(task_id: str, spec: dict[str, Any], *, mode: str) -> lt.Task:
    plan_timeout = int(spec["timeout"])
    timeout, _ = bounded_timeout(plan_timeout, mode)
    cap = cap_for_mode(mode)
    if plan_timeout > cap:
        lt.say(
            f"[task-tests] {task_id}: plan timeout {plan_timeout}s exceeds cap {cap}s — "
            f"running {timeout}s then recording timeout"
        )
    return lt.Task(
        id=task_id,
        count=int(spec["count"]),
        item=str(spec["item"]),
        timeout=timeout,
        kit=tuple(spec.get("kit") or ()),
        impossible=bool(spec.get("impossible")),
        said=spec.get("said"),
    )


def apply_end_policy(data: Path, profile: WorldProfile) -> None:
    if profile.allow_end:
        return
    lt.disable_end(data / "bukkit.yml")


def boot_lab(jar: Path, profile: WorldProfile, container: str = lt.CONTAINER) -> Path:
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
    lt.write_lanes(data / "plugins" / "Minegoon" / "config.yml")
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
    merge_harness_into_lane(lt.state_dir(lane.data, lane.name))
    started = time.time()
    record = lt.run_one(lane, task, repeat, spot, out, revision)
    events = lt.timed_events(lane.data, lane.name, started)
    step_timing = match_step_durations(events, plan) if mode == "full" and plan.steps else []
    plan_timeout = int(
        (step.isolate.get("timeout") if step and step.isolate else plan.full.get("timeout")) or 0
    )
    enforced, _ = bounded_timeout(plan_timeout, mode) if plan_timeout else (record.get("seconds", 0), 0)
    enriched = {
        **record,
        "task_id": plan.id,
        "mode": mode,
        "step_id": step.id if step else None,
        "pass_id": pass_id,
        "expected_sec": step.expected_sec if step else None,
        "expected_trip_sec": plan.full.get("expected_sec"),
        "step_timings": step_timing,
        "first_wrong": first_wrong(record),
        "top_waster": top_waster(record),
        "step_slow": any(row.get("slow") for row in step_timing),
        "hard_cap_sec": cap_for_mode(mode),
        "plan_timeout_sec": plan_timeout,
        "timeout_enforced_sec": enforced,
        "plan_exceeds_cap": plan_timeout > cap_for_mode(mode),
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
        for task_id in ids:
            plan = plans[task_id]
            task_out = out / task_id
            task_out.mkdir(parents=True, exist_ok=True)
            if mode in ("step", "both") and not plan.steps:
                lt.say(f"[task-tests] {task_id}: no plan steps — skip (use --mode full for end-to-end)")
            run_full = mode in ("full", "both") and bool(plan.full)
            if run_full and mode == "both" and plan.full.get("long_full"):
                lt.say(f"[task-tests] {task_id}: skipping long full run in --mode both (use --mode full)")
                run_full = False
            if run_full:
                task = task_from_spec(task_id, plan.full, mode="full")
                for repeat in range(1, REPEATS + 1):
                    lt.say(f"[task-tests] {task_id} full r{repeat}/{REPEATS}")
                    if repeat > 1:
                        lt.put_world_back(lane)
                    record = run_trip(
                        lane=lane,
                        task=task,
                        repeat=repeat,
                        spot=_spot(str(plan.full.get("spot", "spawn")), repeat),
                        out=task_out,
                        revision=revision,
                        plan=plan,
                        mode="full",
                        step=None,
                        pass_id=pass_id,
                    )
                    records.append(record)
            if mode in ("step", "both") and plan.steps:
                steps = [s for s in plan.steps if step_filter in (None, s.id)]
                if step_filter and not steps:
                    continue
                for step in steps:
                    iso = step.isolate
                    if not iso:
                        continue
                    step_task = task_from_spec(f"{task_id}:{step.id}", iso, mode="step")
                    for repeat in range(1, REPEATS + 1):
                        lt.say(f"[task-tests] {task_id} step {step.id} r{repeat}/{REPEATS}")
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
    write_history_dashboard()
    write_committed_summary()
    export_path = export_dashboard()
    lt.say(f"Progress export: {export_path}")
    return records