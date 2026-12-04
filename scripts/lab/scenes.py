"""Scenario and base files: what to ask, where in the world, what the player's base looks like, and what counts as done.

A scenario lives in lab/scenarios/<id>.yaml, a base in lab/bases/<id>.yaml.
Both are checked when they load, so a broken file fails before any server
starts. See docs/07-test-loop.md for the fields.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "lab"
SECTORS = ("gathering", "making", "crops", "animals", "villagers", "building", "camp", "far")
GRADES = ("quick", "errand", "project")
# The suite's seeds. Held-out seeds for the fix loop are in lab/loop.yaml and never appear here.
SEEDS = ("minegoon", "goon-2", "goon-3")
TIMES = {"day": 1000, "noon": 6000, "dusk": 12000, "night": 14000}
WEATHERS = ("clear", "rain", "thunder")


class SceneError(ValueError):
    pass


@dataclass(frozen=True)
class Need:
    """Something the site must have: blocks by id or #tag, or columns of a biome, in a ring around the base."""
    name: str
    blocks: tuple[str, ...] = ()
    biomes: tuple[str, ...] = ()
    at_least: int = 1
    near: int = 0
    far: int = 200
    inside_at_most: int | None = None
    band: tuple[int, int] | None = None
    target: bool = False

    def query(self) -> dict:
        return {"name": self.name, "blocks": list(self.blocks), "biomes": list(self.biomes),
                "atLeast": self.at_least, "from": self.near, "to": self.far,
                "insideAtMost": self.inside_at_most, "band": list(self.band) if self.band else None}


@dataclass(frozen=True)
class Site:
    flat: int = 2
    dry: bool = True
    avoid_biomes: tuple[str, ...] = ("ocean", "deep_ocean", "river", "swamp", "mangrove_swamp")
    needs: tuple[Need, ...] = ()
    center: tuple[int, int] = (0, 0)
    radius: int = 256
    step: int = 32
    pick: int = 3

    @property
    def target(self) -> Need | None:
        """The need a route has to reach for the scenario to be solvable."""
        return next((need for need in self.needs if need.target), self.needs[0] if self.needs else None)

    def query(self, id: str) -> dict:
        return {"id": id, "center": list(self.center), "radius": self.radius, "step": self.step,
                "base": {"flat": self.flat, "dry": self.dry, "avoidBiomes": list(self.avoid_biomes)},
                "needs": [need.query() for need in self.needs], "pick": self.pick}


@dataclass(frozen=True)
class Ask:
    """One of: a typed get, a sentence said to the helper, or a practice fight."""
    get: tuple[int, str] | None = None
    say: str | None = None
    spar: tuple[str, int] | None = None

    def command(self, helper: str) -> list[str]:
        if self.get:
            return ["get", str(self.get[0]), self.get[1]]
        if self.say:
            return ["ask", f"{helper}, {self.say}"]
        assert self.spar
        return ["spar", self.spar[0], str(self.spar[1])]

    def describe(self) -> str:
        if self.get:
            return f"get {self.get[0]} {self.get[1]}"
        if self.say:
            return f'say "{self.say}"'
        assert self.spar
        return f"spar {self.spar[1]} {self.spar[0]}"


@dataclass(frozen=True)
class Probe:
    """What done means, read by the harness, never from the helper's own word.
    `holds` is a minimum count per item, or per #group of items such as #logs.
    `impossible` passes when the helper stops and says why instead."""
    holds: dict[str, int] = field(default_factory=dict)
    impossible: bool = False
    won: bool = False

    def stages(self) -> list[dict[str, int]]:
        """Quarter-way marks toward each count, to say how far a failed run got."""
        if not self.holds:
            return []
        return [{item: max(1, count * share // 4) for item, count in self.holds.items()} for share in (1, 2, 3, 4)]


@dataclass(frozen=True)
class Base:
    """A player's base, as fill and setblock commands relative to the spot the base stands on.
    `box` is the base's extent, (dx1, dy1, dz1, dx2, dy2, dz2); every block in it is protected.
    `start` is where the helper stands when the trip begins. `chests` hold the player's things."""
    id: str
    box: tuple[int, int, int, int, int, int]
    start: tuple[int, int, int]
    ops: tuple[tuple[str, tuple], ...]
    chests: tuple[tuple[tuple[int, int, int], dict[str, int]], ...] = ()

    def commands(self, x: int, y: int, z: int) -> list[list[str]]:
        """The commands that build this base with its floor's top at y - 1, in order."""
        out: list[list[str]] = []
        for kind, args in self.ops:
            if kind == "fill":
                x1, y1, z1, x2, y2, z2, block, *mode = args
                out.append(["fill", *map(str, (x + x1, y + y1, z + z1, x + x2, y + y2, z + z2)), block, *mode])
            else:
                dx, dy, dz, block = args
                out.append(["setblock", str(x + dx), str(y + dy), str(z + dz), block])
        for (dx, dy, dz), items in self.chests:
            spot = [str(x + dx), str(y + dy), str(z + dz)]
            out.append(["setblock", *spot, "chest[facing=north]"])
            for slot, (item, count) in enumerate(items.items()):
                out.append(["item", "replace", "block", *spot, f"container.{slot}", "with", f"minecraft:{item}",
                            str(count)])
        return out

    def extent(self, x: int, y: int, z: int) -> tuple[int, int, int, int, int, int]:
        x1, y1, z1, x2, y2, z2 = self.box
        return x + x1, y + y1, z + z1, x + x2, y + y2, z + z2

    def chest_spots(self, x: int, y: int, z: int) -> list[tuple[int, int, int]]:
        return [(x + dx, y + dy, z + dz) for (dx, dy, dz), _ in self.chests]


@dataclass(frozen=True)
class Scenario:
    id: str
    catalog: str
    sector: str
    grade: str
    ask: Ask
    probe: Probe
    site: Site
    limit: int
    base: Base | None = None
    kit: tuple[str, ...] = ()
    time: str = "day"
    weather: str = "clear"
    repeats: int = 3
    seeds: tuple[str, ...] = SEEDS
    note: str = ""
    variant: str | None = None

    @property
    def stamp(self) -> str:
        """Changes when anything that shapes the site search changes, so a cached answer is not reused."""
        return json.dumps(self.site.query(self.id), sort_keys=True)


def load_all(folder: Path = DATA / "scenarios", bases: Path = DATA / "bases",
             variants: bool = False) -> list[Scenario]:
    """Every scenario, and with `variants` each one's variants after it."""
    known = {path.stem: load_base(path) for path in sorted(bases.glob("*.yaml"))}
    scenarios = []
    for path in sorted(folder.glob("*.yaml")):
        scenarios.append(load(path, known))
        if variants:
            scenarios += expand(path, known)
    ids = [scenario.id for scenario in scenarios]
    duplicates = {id for id in ids if ids.count(id) > 1}
    if duplicates:
        raise SceneError(f"scenario ids used twice: {', '.join(sorted(duplicates))}")
    return scenarios


def load(path: Path, bases: dict[str, Base], raw: dict | None = None, variant: str | None = None) -> Scenario:
    raw = read(path) if raw is None else raw
    where = f"{path.name}" + (f" variant {variant}" if variant else "")
    allowed = {"id", "catalog", "sector", "grade", "ask", "probe", "site", "limit", "base", "kit", "time",
               "weather", "repeats", "seeds", "note", "variants"}
    unknown(raw, allowed, where)
    scenario_id = text(raw, "id", where)
    if scenario_id != path.stem:
        raise SceneError(f"{where}: id {scenario_id} does not match the file name")
    if variant:
        scenario_id = f"{scenario_id}~{variant}"
    sector = choice(raw, "sector", SECTORS, where)
    grade = choice(raw, "grade", GRADES, where)
    base_name = raw.get("base")
    if base_name is not None and base_name not in bases:
        raise SceneError(f"{where}: no base named {base_name} in lab/bases")
    time = raw.get("time", "day")
    if time not in TIMES:
        raise SceneError(f"{where}: time is one of {', '.join(TIMES)}")
    weather = raw.get("weather", "clear")
    if weather not in WEATHERS:
        raise SceneError(f"{where}: weather is one of {', '.join(WEATHERS)}")
    kit = tuple(raw.get("kit") or ())
    for entry in kit:
        if not isinstance(entry, str) or ":" not in entry or not entry.split(":")[1].isdigit():
            raise SceneError(f"{where}: kit entries look like item:count, not {entry!r}")
    return Scenario(
        id=scenario_id,
        catalog=text(raw, "catalog", where),
        sector=sector,
        grade=grade,
        ask=ask(raw.get("ask"), where),
        probe=probe(raw.get("probe") or {}, where),
        site=site(raw.get("site") or {}, where),
        limit=number(raw, "limit", where, low=30),
        base=bases[base_name] if base_name else None,
        kit=kit,
        time=time,
        weather=weather,
        repeats=int(raw.get("repeats", 3)),
        seeds=tuple(raw.get("seeds") or SEEDS),
        note=raw.get("note", ""),
        variant=variant,
    )


def expand(path: Path, bases: dict[str, Base]) -> list[Scenario]:
    """A scenario's variants: each is an overlay on its fields, checked like a scenario of its own.
    `ask` and `probe` are replaced whole, `site.needs` are merged by name, anything else is merged in."""
    raw = read(path)
    out = []
    for name, overlay in (raw.get("variants") or {}).items():
        if not isinstance(overlay, dict):
            raise SceneError(f"{path.name}: variant {name} is a mapping of fields to change")
        out.append(load(path, bases, overlaid(raw, overlay), str(name)))
    return out


def overlaid(raw: dict, overlay: dict) -> dict:
    merged = {key: value for key, value in raw.items() if key != "variants"}
    for key, value in overlay.items():
        if key == "site" and isinstance(value, dict):
            site_raw = dict(merged.get("site") or {})
            for site_key, site_value in value.items():
                if site_key == "needs":
                    by_name = {need["name"]: dict(need) for need in site_raw.get("needs") or ()}
                    for need in site_value:
                        by_name[need["name"]] = by_name.get(need["name"], {}) | need
                    site_raw["needs"] = list(by_name.values())
                else:
                    site_raw[site_key] = site_value
            merged["site"] = site_raw
        else:
            merged[key] = value
    return merged


def load_base(path: Path) -> Base:
    raw = read(path)
    where = f"bases/{path.name}"
    unknown(raw, {"id", "box", "start", "ops", "chests", "note"}, where)
    if raw.get("id") != path.stem:
        raise SceneError(f"{where}: id does not match the file name")
    ops = []
    for op in raw.get("ops") or ():
        if not isinstance(op, dict) or len(op) != 1:
            raise SceneError(f"{where}: each op is one of fill: [...] or setblock: [...]")
        (kind, args), = op.items()
        size = {"fill": (7, 8), "setblock": (4, 4)}.get(kind)
        if size is None or not isinstance(args, list) or not size[0] <= len(args) <= size[1]:
            raise SceneError(f"{where}: bad op {op}")
        ops.append((kind, tuple(args)))
    chests = []
    for chest in raw.get("chests") or ():
        chests.append((triple(chest.get("at"), f"{where} chest"), dict(chest.get("items") or {})))
    box = raw.get("box")
    if not isinstance(box, list) or len(box) != 6:
        raise SceneError(f"{where}: box is [dx1, dy1, dz1, dx2, dy2, dz2]")
    return Base(path.stem, tuple(box), triple(raw.get("start"), where), tuple(ops), tuple(chests))


def ask(raw: object, where: str) -> Ask:
    if not isinstance(raw, dict) or len(raw) != 1:
        raise SceneError(f"{where}: ask is one of get: \"64 oak_log\", say: \"...\", spar: \"zombie 1\"")
    (kind, value), = raw.items()
    if kind == "get":
        count, item = str(value).split()
        return Ask(get=(int(count), item))
    if kind == "say":
        return Ask(say=str(value))
    if kind == "spar":
        mob, count = str(value).split()
        return Ask(spar=(mob, int(count)))
    raise SceneError(f"{where}: ask {kind} is not get, say, or spar")


def probe(raw: dict, where: str) -> Probe:
    unknown(raw, {"holds", "impossible", "won"}, where + " probe")
    holds = {str(item): int(count) for item, count in (raw.get("holds") or {}).items()}
    found = Probe(holds, bool(raw.get("impossible")), bool(raw.get("won")))
    if not (found.holds or found.impossible or found.won):
        raise SceneError(f"{where}: probe needs holds, impossible, or won")
    return found


def site(raw: dict, where: str) -> Site:
    unknown(raw, {"flat", "dry", "avoid_biomes", "needs", "center", "radius", "step", "pick"}, where + " site")
    needs = []
    for entry in raw.get("needs") or ():
        unknown(entry, {"name", "blocks", "biomes", "at_least", "near", "far", "inside_at_most", "band", "target"},
                where + " need")
        if not entry.get("blocks") and not entry.get("biomes"):
            raise SceneError(f"{where}: need {entry.get('name')} has neither blocks nor biomes")
        band = entry.get("band")
        needs.append(Need(
            name=text(entry, "name", where),
            blocks=tuple(entry.get("blocks") or ()),
            biomes=tuple(entry.get("biomes") or ()),
            at_least=int(entry.get("at_least", 1)),
            near=int(entry.get("near", 0)),
            far=int(entry.get("far", 200)),
            inside_at_most=entry.get("inside_at_most"),
            band=tuple(band) if band else None,
            target=bool(entry.get("target")),
        ))
    default = Site()
    return Site(
        flat=int(raw.get("flat", default.flat)),
        dry=bool(raw.get("dry", default.dry)),
        avoid_biomes=tuple(raw.get("avoid_biomes", default.avoid_biomes)),
        needs=tuple(needs),
        center=tuple(raw.get("center", default.center)),
        radius=int(raw.get("radius", default.radius)),
        step=int(raw.get("step", default.step)),
        pick=int(raw.get("pick", default.pick)),
    )


def read(path: Path) -> dict:
    raw = yaml.safe_load(path.read_text())
    if not isinstance(raw, dict):
        raise SceneError(f"{path.name}: not a mapping")
    return raw


def unknown(raw: dict, allowed: set[str], where: str) -> None:
    extra = set(raw) - allowed
    if extra:
        raise SceneError(f"{where}: unknown fields {', '.join(sorted(extra))}")


def text(raw: dict, key: str, where: str) -> str:
    value = raw.get(key)
    if not isinstance(value, str) or not value:
        raise SceneError(f"{where}: {key} is missing")
    return value


def choice(raw: dict, key: str, options: tuple[str, ...], where: str) -> str:
    value = raw.get(key)
    if value not in options:
        raise SceneError(f"{where}: {key} is one of {', '.join(options)}")
    return value


def number(raw: dict, key: str, where: str, low: int = 0) -> int:
    value = raw.get(key)
    if not isinstance(value, int) or value < low:
        raise SceneError(f"{where}: {key} is a number of at least {low}")
    return value


def triple(value: object, where: str) -> tuple[int, int, int]:
    if not isinstance(value, list) or len(value) != 3 or not all(isinstance(part, int) for part in value):
        raise SceneError(f"{where}: a spot is [dx, dy, dz]")
    return tuple(value)
