from __future__ import annotations

import json
from pathlib import Path
from typing import Any

SETUP_VERSION = 1

# Every harness trip runs on easy (hostiles spawn; lower damage). Trip-setup applies and verifies.
DEFAULT_WORLD: dict[str, Any] = {"time": 1000, "weather": "clear", "difficulty": "easy"}


def _parse_kit_entry(entry: str) -> dict[str, Any]:
    item, count = entry.split(":", 1)
    return {"item": item.strip(), "count": int(count)}


def normalize_trip_setup(isolate: dict[str, Any], *, dimension: str) -> dict[str, Any]:
    """Build trip-setup.json body from a catalog isolate block (single source in YAML)."""
    raw = dict(isolate.get("setup") or {})
    inventory: dict[str, Any] = dict(raw.get("inventory") or {})
    slots: list[dict[str, Any]] = list(inventory.get("slots") or [])

    if not slots:
        hotbar = raw.get("hotbar") or isolate.get("hotbar") or []
        for index, entry in enumerate(hotbar):
            if isinstance(entry, str):
                parsed = _parse_kit_entry(entry)
                slots.append({"index": parsed.get("slot", index), **parsed})
            else:
                slot = dict(entry)
                slot.setdefault("index", slot.get("slot", index))
                slots.append(slot)
        pack = raw.get("pack") or isolate.get("pack") or []
        for index, entry in enumerate(pack, start=9):
            if isinstance(entry, str):
                parsed = _parse_kit_entry(entry)
                slots.append({"index": parsed.get("slot", index), **parsed})
            else:
                slot = dict(entry)
                slot.setdefault("index", slot.get("slot", index))
                slots.append(slot)

    kit_lines = isolate.get("kit") or []
    if kit_lines and not slots and not inventory.get("armor"):
        for index, entry in enumerate(kit_lines):
            parsed = _parse_kit_entry(str(entry))
            slots.append({"index": index, "item": parsed["item"], "count": parsed["count"]})

    if slots:
        inventory["slots"] = slots
    if "armor" in raw:
        inventory["armor"] = raw["armor"]
    if "held_slot" in raw:
        inventory["held_slot"] = int(raw["held_slot"])

    spec: dict[str, Any] = {"version": SETUP_VERSION, "dimension": raw.get("dimension", dimension)}
    if raw.get("route_dimension"):
        spec["route_dimension"] = raw["route_dimension"]
    if inventory:
        spec["inventory"] = inventory
    if raw.get("vitals"):
        spec["vitals"] = raw["vitals"]
    elif raw.get("health") is not None or raw.get("food") is not None:
        spec["vitals"] = {
            k: raw[k]
            for k in ("health", "food", "saturation")
            if raw.get(k) is not None
        }
    if raw.get("experience") is not None:
        spec["experience"] = int(raw["experience"])
    if raw.get("effects"):
        spec["effects"] = raw["effects"]
    world: dict[str, Any] = {**DEFAULT_WORLD, **dict(raw.get("world") or {})}
    if raw.get("time") is not None:
        world["time"] = int(raw["time"])
    if raw.get("weather"):
        world["weather"] = str(raw["weather"])
    spec["world"] = world
    if raw.get("position"):
        spec["position"] = raw["position"]
    if raw.get("memory"):
        spec["memory"] = raw["memory"]
    if raw.get("harness"):
        spec["harness"] = raw["harness"]
    return spec


def write_trip_setup(path: Path, spec: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(spec, indent=2) + "\n")


def read_setup_result(path: Path) -> tuple[bool, list[str]]:
    if not path.exists():
        return False, [f"missing result file {path}"]
    data = json.loads(path.read_text())
    return bool(data.get("ok")), list(data.get("errors") or [])