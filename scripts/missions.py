"""Runs whole missions with the model on the bench server and checks the world after.

Each mission builds a scene, asks for something in plain words with /minegoon
ask (the same path as chat), waits for the mission to end, and tests what the
world shows. It prints every call the model made with its receipt. Needs the
server from scripts/bench-server.sh started with OPENROUTER_API_KEY set.
"""

import json
import re
import sqlite3
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from bench import HELPER, Bench, Failed, expect, give, storage_wall  # noqa: E402

MISSIONS = {}


def mission(fn):
    MISSIONS[fn.__name__] = fn
    return fn


class Missions:
    def __init__(self, bench: Bench, data: Path):
        self.bench = bench
        self.db = data / "plugins" / "Minegoon" / "minegoon.db"

    def ask(self, request: str, timeout: float = 900) -> dict:
        before = len(self.bench._lines())
        self.bench.cmd(f"minegoon ask {request}")
        deadline = time.time() + timeout
        while time.time() < deadline:
            for line in self.bench._lines()[before:]:
                record = json.loads(line)
                if "mission" in record:
                    self.show(record["mission"])
                    return record
            time.sleep(2)
        self.bench.cmd("minegoon stop")
        raise Failed(f"the mission did not end in {timeout} seconds")

    def receipts(self, mission_id: int) -> list[str]:
        row = sqlite3.connect(self.db).execute("SELECT log FROM missions WHERE id = ?", (mission_id,)).fetchone()
        lines = [json.loads(line) for line in row[0].splitlines() if line]
        return [line["receipt"]["observed"] for line in lines if line.get("receipt")]

    def show(self, mission_id: int) -> None:
        row = sqlite3.connect(self.db).execute(
            "SELECT request, status, reason, log, cost FROM missions WHERE id = ?", (mission_id,)).fetchone()
        request, status, reason, log, cost = row
        print(f"  mission {mission_id} \"{request}\": {status} ({reason}), ${cost:.3f}")
        for line in (json.loads(text) for text in log.splitlines() if text):
            if line.get("note"):
                print(f"    note: {line['note']}")
            else:
                receipt = line.get("receipt") or {}
                print(f"    {line['tool']} {json.dumps(line['args'])}")
                print(f"      -> {'ok' if receipt.get('confirmed') else 'refused'} {receipt.get('observed', '')[:400]}")


def holds(bench: Bench, x: int, y: int, z: int, item: str) -> int:
    found = re.search(r"count: (\d+)", bench.cmd(f"execute if items block {x} {y} {z} container.* minecraft:{item}"),
                      re.IGNORECASE)
    return int(found.group(1)) if found else 0


@mission
def sort_a_messy_chest(bench: Bench, run: Missions) -> None:
    storage_wall(bench)
    bench.cmd("setblock 10 -60 3 chest[facing=north]")
    for slot, (item, count) in enumerate([("diamond", 3), ("oak_log", 12), ("rotten_flesh", 5), ("string", 4)]):
        bench.cmd(f"item replace block 10 -60 3 container.{slot} with {item} {count}")
    record = run.ask("sort the unlabelled chest at 10 -60 3 into my labelled storage next to it")
    expect(record["status"] == "done", record.get("reason") or record["status"])
    expect(holds(bench, 3, -60, 3, "diamond") + holds(bench, 4, -60, 3, "diamond") == 3, "the diamonds are not with the diamond frame")
    expect(holds(bench, 8, -60, 3, "oak_log") == 12, "the logs are not in the Wood chest")
    expect(holds(bench, 6, -60, 3, "rotten_flesh") == 5 and holds(bench, 6, -60, 3, "string") == 4,
           "the rest is not in the Misc barrel")


@mission
def build_a_delayed_lamp(bench: Bench, run: Missions) -> None:
    give(bench, {"lever": 2, "repeater": 2, "redstone_lamp": 2, "redstone": 8, "stone": 8})
    record = run.ask("build a lamp that lights a moment after a lever is flipped, in a row going east from "
                     "0 -60 8, then test that it works and leave it off")
    expect(record["status"] == "done", record.get("reason") or record["status"])
    row = [bench.cmd(f"execute if block {x} -60 8 redstone_lamp") for x in range(0, 8)]
    expect(any("passed" in result for result in row), "no lamp in the row")
    expect("passed" in bench.cmd("execute if block 0 -60 8 lever"), "no lever at the start of the row")
    tested = [receipt for receipt in run.receipts(record["mission"]) if "lit=true" in receipt]
    expect(tested, "the model never saw the lamp light")


@mission
def shear_the_sheep_and_breed_the_cows(bench: Bench, run: Missions) -> None:
    bench.cmd("fill 2 -60 2 10 -60 10 oak_fence")
    bench.cmd("fill 3 -60 3 9 -60 9 air")
    bench.cmd("setblock 2 -60 6 oak_fence_gate[facing=west]")
    for x, z in ((4, 4), (6, 4), (8, 4)):
        bench.cmd(f"summon sheep {x} -60 {z}")
    bench.cmd("summon cow 4 -60 8")
    bench.cmd("summon cow 8 -60 8")
    give(bench, {"shears": 1, "wheat": 4})
    bench.cmd("gamerule advance_time false")
    try:
        record = run.ask("shear the sheep in the pen next to you and breed the two cows in it")
    finally:
        bench.cmd("gamerule advance_time true")
    expect(record["status"] == "done", record.get("reason") or record["status"])
    pen = "x=3,y=-60,z=3,dx=6,dy=1,dz=6"
    expect("Count: 3" in bench.cmd(f"execute if entity @e[type=sheep,{pen},nbt={{Sheared:1b}}]"),
           "not every sheep in the pen was sheared")
    deadline = time.time() + 15
    while time.time() < deadline and "Count: 3" not in bench.cmd(f"execute if entity @e[type=cow,{pen}]"):
        time.sleep(1)
    expect("Count: 3" in bench.cmd(f"execute if entity @e[type=cow,{pen}]"), "no calf in the pen")


@mission
def a_long_walk_is_cut_short_and_a_note_interrupts(bench: Bench, run: Missions) -> None:
    """The bench config sets agent.max-tool-minutes to 1, so a 400-block walk is stopped part way."""
    def amend_later():
        time.sleep(25)
        bench.cmd("minegoon ask and also grab one dirt block on the way")
    threading.Thread(target=amend_later, daemon=True).start()
    record = run.ask("walk east to 400 -60 0", timeout=600)
    receipts = run.receipts(record["mission"])
    expect(any("added:" in receipt for receipt in receipts), "no tool call was stopped by the note")
    expect(any("still going after" in receipt for receipt in receipts), "no tool call was stopped by the time cap")
    expect(record["status"] == "done", record.get("reason") or record["status"])


def main() -> None:
    data = Path(sys.argv[1])
    wanted = sys.argv[2:] or list(MISSIONS)
    bench = Bench(data)
    run = Missions(bench, data)
    passed = 0
    for name in wanted:
        bench.reset()
        bench.cmd(f"tp {HELPER} 0.5 -60 0.5 0 0")
        started = time.time()
        print(f"{name}:", flush=True)
        try:
            MISSIONS[name](bench, run)
            passed += 1
            print(f"PASS {name} ({time.time() - started:.0f} s)", flush=True)
        except Failed as failure:
            print(f"FAIL {name}: {failure}", flush=True)
    print(f"{passed} of {len(wanted)} passed")
    sys.exit(0 if passed == len(wanted) else 1)


if __name__ == "__main__":
    main()
