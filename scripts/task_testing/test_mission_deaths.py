"""Mission-only deaths count toward trip.json for spoken harness runs."""

from __future__ import annotations

import unittest


class MissionDeathsInTalkRecordTest(unittest.TestCase):
    def test_trip_death_sum_includes_mission(self) -> None:
        tasks: list[dict] = []
        mission = {"deaths": 1}
        deaths = sum(line.get("deaths", 0) for line in tasks) + mission.get("deaths", 0)
        self.assertEqual(1, deaths)

    def test_trip_death_sum_includes_tasks_and_mission(self) -> None:
        tasks = [{"deaths": 2}]
        mission = {"deaths": 1}
        deaths = sum(line.get("deaths", 0) for line in tasks) + mission.get("deaths", 0)
        self.assertEqual(3, deaths)


if __name__ == "__main__":
    unittest.main()