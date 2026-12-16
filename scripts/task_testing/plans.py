from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Any

import yaml

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "harness" / "task-plans" / "catalog.yaml"


@dataclass(frozen=True)
class WorldProfile:
    name: str
    level_type: str
    allow_nether: str
    allow_end: bool

    def compose_env(self) -> dict[str, str]:
        import os

        return {
            "LAB_MEMORY": os.environ.get("LAB_MEMORY", "2560M"),
            "LAB_CAP": os.environ.get("LAB_CAP", "4g"),
            "LEVEL_TYPE": self.level_type,
            "ALLOW_NETHER": self.allow_nether,
        }


@dataclass(frozen=True)
class StepPlan:
    id: str
    label: str
    expected_sec: float
    done_match: str
    isolate: dict[str, Any]
    activity: str | None = None


@dataclass(frozen=True)
class TaskPlan:
    id: str
    profile: WorldProfile
    full: dict[str, Any]
    steps: tuple[StepPlan, ...]
    enabled: bool = True
    group: str | None = None
    defer: str | None = None


def load_catalog(path: Path | None = None) -> tuple[dict[str, WorldProfile], dict[str, TaskPlan]]:
    raw = yaml.safe_load((path or CATALOG).read_text())
    if raw.get("version") != 1:
        raise ValueError(f"Unsupported catalog version {raw.get('version')}")
    profiles = {
        name: WorldProfile(
            name=name,
            level_type=spec["level_type"],
            allow_nether=str(spec.get("allow_nether", False)).lower(),
            allow_end=bool(spec.get("allow_end", False)),
        )
        for name, spec in raw["profiles"].items()
    }
    tasks: dict[str, TaskPlan] = {}
    for task_id, body in raw["tasks"].items():
        if body is None:
            continue
        defer = body.get("defer")
        if isinstance(defer, str):
            defer = defer.strip() or None
        enabled = bool(body.get("enabled", True)) and not defer
        profile = profiles[body["profile"]]
        steps = tuple(
            StepPlan(
                id=step["id"],
                label=step["label"],
                expected_sec=float(step.get("expected_sec", 60)),
                done_match=step.get("done_match", ""),
                isolate=step.get("isolate") or {},
                activity=step.get("activity"),
            )
            for step in body.get("steps", [])
        )
        tasks[task_id] = TaskPlan(
            id=task_id,
            profile=profile,
            full=body.get("full") or {},
            steps=steps,
            enabled=enabled,
            group=body.get("group"),
            defer=defer,
        )
    return profiles, tasks


def list_task_ids(
    tasks: dict[str, TaskPlan],
    only: set[str] | None,
    *,
    group: str | None = None,
) -> list[str]:
    ids = [
        task_id
        for task_id, plan in tasks.items()
        if plan.enabled and (group is None or plan.group == group)
    ]
    ids.sort()
    if only is None:
        return ids
    missing = only - set(ids)
    if missing:
        raise SystemExit(f"Unknown or disabled tasks: {', '.join(sorted(missing))}")
    return [task_id for task_id in ids if task_id in only]