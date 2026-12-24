import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from task_testing.setup import write_trip_setup
from task_testing.trip_setup_runner import sync_trip_setup_position


class TripSetupSyncTest(unittest.TestCase):
    def test_sync_updates_position_from_helper(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            lane = mock.Mock()
            lane.helper = "Helper-1"
            lane.data = Path(tmp)
            lane.name = "p"
            lane_dir = lane.data / "plugins" / "Minegoon" / "p"
            lane_dir.mkdir(parents=True)
            spec = lane_dir / "trip-setup.json"
            write_trip_setup(spec, {"version": 1, "position": {"x": -31.5, "y": 70.0, "z": -47.5}})

            lt = mock.Mock()
            lt.state_dir.return_value = lane_dir
            lt.position.return_value = (-32, 68, -48)

            sync_trip_setup_position(lane, lt)

            pos = json.loads(spec.read_text())["position"]
            self.assertEqual(pos["x"], -31.5)
            self.assertEqual(pos["y"], 68.0)
            self.assertEqual(pos["z"], -47.5)


if __name__ == "__main__":
    unittest.main()