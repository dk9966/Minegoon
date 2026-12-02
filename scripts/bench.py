"""Checks the helper's world tools on a local Paper server, without Docker or a model.

Each check builds a small scene with commands, runs one or more tools by hand
with /minegoon tool, and tests what the receipts say and what the world shows.
The server must be running with RCON on 127.0.0.1:25575 (password "bench") in
a flat world, the data folder given as the first argument.

    python3 scripts/bench.py /path/to/server [check ...]
"""

import json
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from rcon import Rcon  # noqa: E402

HELPER = "Builder"
FLOOR = -61
"""The top grass layer of a default flat world; the helper stands on y -60."""


class Failed(Exception):
    pass


class Bench:
    def __init__(self, data: Path):
        self.results = data / "plugins" / "Minegoon" / "results.jsonl"
        self.rcon = Rcon()

    def cmd(self, command: str) -> str:
        return re.sub(r"§.", "", self.rcon.run(command))

    def tool(self, name: str, args: dict | None = None, timeout: float = 300) -> dict:
        before = self._lines()
        self.cmd(f"minegoon tool {name} {json.dumps(args or {})}")
        deadline = time.time() + timeout
        while time.time() < deadline:
            for line in self._lines()[len(before):]:
                record = json.loads(line)
                if "tool" in record and record["tool"]["tool"] == name:
                    return record["tool"]
            time.sleep(0.25)
        self.cmd("minegoon stop")
        raise Failed(f"{name} did not finish in {timeout} seconds")

    def holds(self, item: str) -> int:
        out = self.cmd(f"clear {HELPER} minecraft:{item} 0")
        found = re.search(r"Found (\d+)", out)
        return int(found.group(1)) if found else 0

    def count(self, entity: str, radius: int = 14) -> int:
        """How many are on the reset floor; animals spawn on their own further out."""
        found = re.search(r"Count: (\d+)",
                          self.cmd(f"execute if entity @e[type={entity},x=0,y=-60,z=0,distance=..{radius}]"))
        return int(found.group(1)) if found else 0

    def is_block(self, x: int, y: int, z: int, block: str) -> bool:
        return "passed" in self.cmd(f"execute if block {x} {y} {z} {block}")

    def reset(self, radius: int = 14) -> None:
        """An empty flat floor around spawn, the helper at 0 -60 0 holding nothing."""
        self.cmd("kill @e[type=!player]")
        r = radius
        self.cmd(f"fill {-r} -60 {-r} {r} -50 {r} air")
        self.cmd(f"fill {-r} {FLOOR} {-r} {r} {FLOOR} {r} grass_block")
        self.cmd(f"clear {HELPER}")
        self.cmd(f"tp {HELPER} 0.5 -60 0.5 0 0")
        self.cmd("time set day")
        self.cmd("weather clear")
        time.sleep(1)
        self.cmd("kill @e[type=item]")

    def _lines(self) -> list[str]:
        if not self.results.exists():
            return []
        return self.results.read_text().splitlines()


def expect(condition: bool, what: str) -> None:
    if not condition:
        raise Failed(what)


def say(receipt: dict) -> str:
    return ("ok " if receipt["ok"] else "refused ") + receipt["observed"]


CHECKS = {}


def check(fn):
    CHECKS[fn.__name__] = fn
    return fn


def storage_wall(bench: Bench) -> None:
    """A double chest labelled by a diamond frame, a barrel with a Misc sign, a chest named Wood."""
    for command in [
        "setblock 3 -60 3 chest[facing=north,type=left]", "setblock 4 -60 3 chest[facing=north,type=right]",
        "setblock 3 -59 4 stone", "setblock 4 -59 4 stone",
        'summon item_frame 3 -59 3 {Facing:2b,Item:{id:"minecraft:diamond",count:1}}',
        "setblock 6 -60 3 barrel[facing=up]",
        'setblock 6 -60 2 oak_wall_sign[facing=north]{front_text:{messages:["Misc","","",""]}}',
        'setblock 8 -60 3 chest[facing=north]{CustomName:"Wood"}',
        "item replace block 6 -60 3 container.0 with cobblestone 10",
    ]:
        bench.cmd(command)


@check
def survey_groups_storage_and_circuits(bench: Bench) -> None:
    storage_wall(bench)
    for command in ["setblock 0 -60 6 lever[face=floor,facing=north]", "setblock 1 -60 6 redstone_wire",
                    "setblock 2 -60 6 redstone_lamp"]:
        bench.cmd(command)
    seen = bench.tool("survey")["observed"]
    expect("double chest at 3 -60 3 and 4 -60 3, item frame showing diamond above it;" in seen, seen)
    expect('barrel at 6 -60 3 (closed), sign saying "Misc" on it' in seen, seen)
    expect('chest at 8 -60 3, named "Wood"' in seen, seen)
    expect("3 parts spanning 0 -60 6 to 2 -60 6" in seen, seen)


@check
def open_put_take_and_remember(bench: Bench) -> None:
    storage_wall(bench)
    bench.cmd(f"give {HELPER} diamond 5")
    opened = bench.tool("open", {"at": [6, -60, 3]})
    expect(opened["ok"] and "holds 10 cobblestone" in opened["observed"], say(opened))
    put = bench.tool("put", {"at": [4, -60, 3], "item": "diamond"})
    expect(put["ok"] and "put in 5 diamond" in put["observed"], say(put))
    taken = bench.tool("take", {"at": [6, -60, 3], "item": "cobblestone", "count": 4})
    expect(taken["ok"] and "now it holds 6 cobblestone" in taken["observed"], say(taken))
    expect(bench.holds("diamond") == 0 and bench.holds("cobblestone") == 4, "inventory after put and take")
    empty = bench.tool("take", {"at": [8, -60, 3]})
    expect(not empty["ok"] and "it is empty" in empty["observed"], say(empty))
    seen = bench.tool("survey")["observed"]
    expect("holds 5 diamond (opened" in seen and "holds 6 cobblestone (opened" in seen, seen)


@check
def lever_lights_a_lamp(bench: Bench) -> None:
    for command in ["setblock 0 -60 6 lever[face=floor,facing=north]", "setblock 1 -60 6 redstone_wire",
                    "setblock 2 -60 6 redstone_lamp"]:
        bench.cmd(command)
    used = bench.tool("use_block", {"at": [0, -60, 6]})
    expect(used["ok"] and "powered=true" in used["observed"], say(used))
    expect(bench.is_block(2, -60, 6, "redstone_lamp[lit=true]"), "the lamp did not light")
    scanned = bench.tool("scan", {"from": [0, -60, 6], "to": [2, -60, 6]})["observed"]
    expect("redstone_lamp[lit=true]" in scanned and "\ny -60:\na b c" in scanned, scanned)


@check
def repeater_delay_goes_up_by_one(bench: Bench) -> None:
    bench.cmd("setblock 0 -60 4 repeater[facing=south,delay=1]")
    used = bench.tool("use_block", {"at": [0, -60, 4]})
    expect(used["ok"] and bench.is_block(0, -60, 4, "repeater[delay=2]"), say(used))


@check
def watch_times_a_button_pulse_through_a_repeater(bench: Bench) -> None:
    for command in ["setblock 0 -60 6 stone_button[face=floor,facing=north]",
                    "setblock 1 -60 6 repeater[facing=west,delay=4]", "setblock 2 -60 6 redstone_lamp"]:
        bench.cmd(command)
    watched = bench.tool("watch", {"from": [0, -60, 6], "to": [2, -60, 6], "ticks": 60, "use": [0, -60, 6]})
    seen = watched["observed"]
    expect(watched["ok"] and "tick 0: stone_button at 0 -60 6 powered=true" in seen, seen)
    lit = re.search(r"tick (\d+): [^\n]*redstone_lamp at 2 -60 6 lit=true", seen)
    expect(lit is not None and 6 <= int(lit.group(1)) <= 12, seen)
    expect(re.search(r"tick \d+: [^\n]*stone_button at 0 -60 6 powered=false", seen) is not None, seen)


@check
def watch_catches_every_pulse_of_an_observer_clock(bench: Bench) -> None:
    bench.cmd("setblock 0 -60 8 observer[facing=east]")
    bench.cmd("setblock 1 -60 8 observer[facing=west]")
    watched = bench.tool("watch", {"from": [0, -60, 8], "to": [1, -60, 8], "ticks": 40})
    seen = watched["observed"]
    expect(watched["ok"] and "Watched 40 ticks" in seen, seen)
    expect(re.search(r"Repeating: observer at 0 -60 8 every \d+ ticks", seen) is not None, seen)


def give(bench: Bench, items: dict[str, int]) -> None:
    for item, count in items.items():
        bench.cmd(f"give {HELPER} {item} {count}")


@check
def build_lever_lamp_and_it_works(bench: Bench) -> None:
    missing = bench.tool("build", {"blueprint": "lever_lamp", "at": [0, -60, 6]})
    expect(not missing["ok"] and "needs" in missing["observed"] and "nothing was built" in missing["observed"],
           say(missing))
    give(bench, {"lever": 1, "repeater": 1, "redstone_lamp": 1})
    bench.cmd("setblock 1 -60 6 stone")
    built = bench.tool("build", {"blueprint": "lever_lamp", "at": [0, -60, 6]})
    expect(built["ok"] and "Built 3 of 3" in built["observed"], say(built))
    expect(bench.is_block(0, -60, 6, "lever[face=floor]"), "the lever is not on the floor")
    expect(bench.is_block(1, -60, 6, "repeater[facing=west,delay=3]"), "the repeater is not set to 3 facing west")
    watched = bench.tool("watch", {"from": [0, -60, 6], "to": [2, -60, 6], "ticks": 20, "use": [0, -60, 6]})
    expect("tick 6: repeater at 1 -60 6 powered=true; redstone_lamp at 2 -60 6 lit=true" in watched["observed"],
           say(watched))
    again = bench.tool("build", {"blueprint": "lever_lamp", "at": [0, -60, 6]})
    expect(again["ok"] and "already built" in again["observed"], say(again))


@check
def build_observer_clock_and_it_blinks(bench: Bench) -> None:
    give(bench, {"observer": 2, "redstone_lamp": 1})
    built = bench.tool("build", {"blueprint": "observer_clock", "at": [0, -60, 6]})
    expect(built["ok"], say(built))
    watched = bench.tool("watch", {"from": [0, -60, 6], "to": [2, -60, 6], "ticks": 40})
    expect("Repeating: observer at 1 -60 6 every 6 ticks; observer at 2 -60 6 every 6 ticks" in watched["observed"],
           say(watched))
    expect(bench.is_block(0, -60, 6, "redstone_lamp[lit=true]"), "the lamp is not lit")


@check
def build_hopper_chest(bench: Bench) -> None:
    give(bench, {"chest": 1, "hopper": 1})
    built = bench.tool("build", {"blueprint": "hopper_chest", "at": [3, -60, 6]})
    expect(built["ok"], say(built))
    expect(bench.is_block(3, -60, 6, "chest") and bench.is_block(3, -59, 6, "hopper[facing=down]"), say(built))


@check
def save_a_build_and_make_it_again_elsewhere(bench: Bench) -> None:
    for command in ["setblock 0 -60 6 lever[face=floor,facing=east]", "setblock 1 -60 6 redstone_wire",
                    "setblock 2 -60 6 repeater[facing=west,delay=2]", "setblock 3 -60 6 redstone_lamp"]:
        bench.cmd(command)
    saved = bench.tool("save_blueprint", {"name": "bench_line", "about": "a lever, wire, repeater and lamp",
                                          "from": [0, -60, 6], "to": [3, -60, 6]})
    expect(saved["ok"] and "Saved 4 blocks" in saved["observed"], say(saved))
    listed = bench.tool("blueprints")
    expect("bench_line (4 east, 1 up, 1 south)" in listed["observed"], say(listed))
    give(bench, {"lever": 1, "redstone": 1, "repeater": 1, "redstone_lamp": 1})
    built = bench.tool("build", {"blueprint": "bench_line", "at": [0, -60, -6]})
    expect(built["ok"] and "Built 4 of 4" in built["observed"], say(built))
    for x, block in [(0, "lever[face=floor,facing=east]"), (1, "redstone_wire"),
                     (2, "repeater[facing=west,delay=2]"), (3, "redstone_lamp")]:
        expect(bench.is_block(x, -60, -6, block), f"{block} is missing at {x} -60 -6: {say(built)}")


@check
def survey_lists_creatures_and_the_helper_shears_leads_and_names_one(bench: Bench) -> None:
    bench.cmd("summon sheep 3 -60 3 {NoAI:1b,Color:14b}")
    seen = bench.tool("survey")["observed"]
    expect("1 sheep (red, has wool) at 3 -60 3" in seen, seen)
    give(bench, {"shears": 1, "lead": 1})
    bench.cmd(f'give {HELPER} name_tag[custom_name="Dolly"]')
    sheared = bench.tool("use_creature", {"kind": "sheep", "holding": "shears"})
    expect(sheared["ok"] and "is now red, sheared" in sheared["observed"] and "gained" in sheared["observed"]
           and "red_wool" in sheared["observed"], say(sheared))
    led = bench.tool("use_creature", {"kind": "sheep", "holding": "lead"})
    expect(led["ok"] and "on a lead" in led["observed"], say(led))
    named = bench.tool("use_creature", {"kind": "sheep", "holding": "name_tag"})
    expect(named["ok"] and 'named "Dolly"' in named["observed"], say(named))


@check
def milk_a_cow_and_breed_two(bench: Bench) -> None:
    bench.cmd("summon cow 3 -60 3")
    bench.cmd("summon cow 4 -60 3")
    expect(bench.count("cow") == 2, f"{bench.count('cow')} cows at the start, not 2")
    give(bench, {"bucket": 1, "wheat": 2})
    milked = bench.tool("use_creature", {"kind": "cow", "holding": "bucket"})
    expect(milked["ok"] and "gained 1 milk_bucket and used 1 bucket" in milked["observed"], say(milked))
    fed = bench.tool("use_creature", {"kind": "cow", "holding": "wheat", "count": 2})
    expect(fed["ok"] and fed["observed"].count("in love") == 2 and bench.holds("wheat") == 0, say(fed))
    deadline = time.time() + 20
    while time.time() < deadline and bench.count("cow") < 3:
        time.sleep(1)
    expect(bench.count("cow") == 3, f"{bench.count('cow')} cows, not 3 after breeding")


@check
def trade_lists_offers_and_buys(bench: Bench) -> None:
    bench.cmd('summon villager 3 -60 3 {NoAI:1b,VillagerData:{profession:"minecraft:farmer",level:1,'
              'type:"minecraft:plains"},Offers:{Recipes:[{buy:{id:"minecraft:wheat",count:20},'
              'sell:{id:"minecraft:emerald",count:1},maxUses:16}]}}')
    give(bench, {"wheat": 64})
    listed = bench.tool("trade")
    expect(listed["ok"] and "1. 20 wheat -> 1 emerald (made 0 of 16" in listed["observed"], say(listed))
    traded = bench.tool("trade", {"offer": 1, "times": 2})
    expect(traded["ok"] and "Traded 2 times" in traded["observed"]
           and "gained 2 emerald and used 40 wheat" in traded["observed"], say(traded))
    expect(bench.holds("emerald") == 2 and bench.holds("wheat") == 24, "inventory after trading")


PLACEMENTS = [
    ("repeater", [-4, -60, -3], "west", "repeater[facing=west]"),
    ("piston", [-2, -60, -3], "up", "piston[facing=up]"),
    ("piston", [-2, -60, -1], "east", "piston[facing=east]"),
    ("observer", [0, -60, -3], "south", "observer[facing=south]"),
    ("hopper", [2, -60, -3], "east", "hopper[facing=east]"),
    ("torch", [4, -60, -5], "south", "wall_torch[facing=south]"),
    ("oak_stairs", [2, -60, 3], "west", "oak_stairs[facing=west]"),
    ("oak_log", [4, -60, 3], "east", "oak_log[axis=x]"),
    ("lever", [-4, -60, 3], None, "lever[face=floor]"),
]


@check
def place_block_faces_the_way_asked(bench: Bench) -> None:
    for item in {placement[0] for placement in PLACEMENTS} | {"dirt"}:
        bench.cmd(f"give {HELPER} {item} 16")
    bench.cmd("fill -6 -60 -6 6 -60 -6 stone")
    wrong = []
    for item, at, facing, want in PLACEMENTS:
        args = {"item": item, "at": at} | ({"facing": facing} if facing else {})
        receipt = bench.tool("place_block", args)
        if not bench.is_block(*at, want):
            wrong.append(f"{item} {facing}: {say(receipt)}")
    expect(not wrong, "; ".join(wrong))
    expect(bench.is_block(3, -60, -3, "air") and bench.is_block(5, -60, 3, "air"), "a throwaway block was left")


@check
def break_block_picks_up_the_drop_and_spares_builds(bench: Bench) -> None:
    bench.cmd("setblock 2 -60 2 dirt")
    broken = bench.tool("break_block", {"at": [2, -60, 2]})
    expect(broken["ok"] and bench.is_block(2, -60, 2, "air"), say(broken))
    expect(bench.holds("dirt") == 1, "the dirt was not picked up")
    bench.cmd("setblock 2 -60 2 oak_planks")
    spared = bench.tool("break_block", {"at": [2, -60, 2]})
    expect(not spared["ok"] and "not allowed" in spared["observed"], say(spared))


@check
def a_gate_built_where_the_helper_once_placed_a_fence_is_spared(bench: Bench) -> None:
    give(bench, {"oak_fence": 1})
    bench.tool("place_block", {"item": "oak_fence", "at": [2, -60, 6]})
    bench.cmd("fill 2 -60 2 10 -60 10 oak_fence")
    bench.cmd("fill 3 -60 3 9 -60 9 air")
    bench.cmd("setblock 2 -60 6 oak_fence_gate[facing=west]")
    bench.cmd(f"clear {HELPER}")
    inside = bench.tool("go_to", {"at": [5, -60, 6], "within": 1})
    expect(inside["ok"], say(inside))
    expect(bench.is_block(2, -60, 6, "oak_fence_gate"), "the gate was broken")
    expect(bench.holds("oak_fence") == 0, "a fence was broken")


@check
def walks_through_a_gate_and_a_door_and_closes_them(bench: Bench) -> None:
    """A pen and a stone hut, each closed all round, so the only way in is the gate or the door."""
    bench.cmd("fill 2 -60 2 6 -60 6 oak_fence")
    bench.cmd("fill 3 -60 3 5 -60 5 air")
    bench.cmd("setblock 2 -60 4 oak_fence_gate[facing=west]")
    bench.cmd("fill 2 -61 -6 6 -57 -2 stone")
    bench.cmd("fill 3 -60 -5 5 -58 -3 air")
    bench.cmd("setblock 2 -60 -4 oak_door[facing=west,half=lower]")
    bench.cmd("setblock 2 -59 -4 oak_door[facing=west,half=upper]")
    for goal, name, closed in (([4, -60, 4], "gate", "oak_fence_gate[open=false]"),
                               ([4, -60, -4], "door", "oak_door[open=false]")):
        inside = bench.tool("go_to", {"at": goal, "within": 1})
        at = re.search(r"Now at (-?\d+) (-?\d+) (-?\d+)", inside["observed"])
        expect(inside["ok"] and at and 3 <= int(at[1]) <= 5 and abs(int(at[3]) - goal[2]) <= 1, say(inside))
        expect(bench.is_block(2, -60, goal[2], closed), f"the {name} was left open or broken")
    expect(bench.holds("dirt") + bench.holds("stone") + bench.holds("cobblestone") == 0, "it dug its way in")


@check
def walks_away_from_beside_a_fence_post(bench: Bench) -> None:
    """Pressed against a corner post, the body is inside the post's cell but not inside the post."""
    bench.cmd("fill 2 -60 2 4 -60 4 oak_fence")
    bench.cmd(f"tp {HELPER} 2.075 -60 2.497")
    away = bench.tool("go_to", {"at": [-3, -60, -3], "within": 1})
    expect(away["ok"], say(away))


def main() -> None:
    data = Path(sys.argv[1])
    wanted = sys.argv[2:] or list(CHECKS)
    bench = Bench(data)
    passed = 0
    for name in wanted:
        bench.reset()
        started = time.time()
        try:
            CHECKS[name](bench)
            passed += 1
            print(f"PASS {name} ({time.time() - started:.0f} s)", flush=True)
        except Failed as failure:
            print(f"FAIL {name}: {failure}", flush=True)
    print(f"{passed} of {len(wanted)} passed")
    sys.exit(0 if passed == len(wanted) else 1)


if __name__ == "__main__":
    main()
