import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from task_testing.setup import DEFAULT_WORLD, normalize_trip_setup


def test_peaceful_world_defaults():
    spec = normalize_trip_setup({"kit": ["torch:1"], "spot": "spawn"}, dimension="lane-a")
    assert spec["world"]["difficulty"] == "peaceful"
    assert spec["world"]["time"] == DEFAULT_WORLD["time"]


if __name__ == "__main__":
    test_peaceful_world_defaults()
    print("setup ok")