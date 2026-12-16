import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.setup import normalize_trip_setup


def test_kit_becomes_slots():
    spec = normalize_trip_setup(
        {"kit": ["wooden_pickaxe:1", "cobblestone:32"], "timeout": 180},
        dimension="run_a",
    )
    slots = spec["inventory"]["slots"]
    assert slots[0]["item"] == "wooden_pickaxe"
    assert slots[1]["count"] == 32


def test_setup_hotbar_and_armor():
    spec = normalize_trip_setup(
        {
            "setup": {
                "armor": {"head": "golden_helmet"},
                "hotbar": [{"slot": 0, "item": "gold_ingot", "count": 16}],
                "held_slot": 0,
                "vitals": {"health": 20, "food": 20},
            }
        },
        dimension="run_a",
    )
    assert spec["inventory"]["held_slot"] == 0
    assert spec["inventory"]["armor"]["head"] == "golden_helmet"
    assert spec["vitals"]["food"] == 20


if __name__ == "__main__":
    test_kit_becomes_slots()
    test_setup_hotbar_and_armor()
    print("test_setup ok")