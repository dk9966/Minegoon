"""The critic's gates, metrics and moments, the grade report, and the judge's agreement measures, on small traces."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from lab import critic, grade, labels, pages, trace
from lab.tests.fixtures import Writer

RECORD = {"id": "t1", "scenario": "chop", "sector": "Gathering", "grade": "Errand", "status": "done",
          "outcome": "finished", "probe_met": True, "probe": {"holds": {"oak_log": 4}}, "ask": "get 4 oak_log",
          "best_ticks": 40, "best_blocks": 10.0, "seconds": 30, "stage": 4, "tps": [20.0]}


def trip_of(writer: Writer) -> trace.Trip:
    return trace.parse(writer.text().splitlines())


class GatesTest(unittest.TestCase):
    def test_a_clean_trip_passes(self):
        trip = trip_of(Writer().walk((0, 64, 0), (10, 64, 0), 40).event("pickup", item="oak_log", n=4))
        verdict = critic.judge_trip(RECORD, trip, {})
        self.assertTrue(verdict.passed)
        self.assertEqual(verdict.metrics["path_efficiency"], 1.0)

    def test_breaking_the_base_or_emptying_a_chest_fails(self):
        trip = trip_of(Writer().event("break", b="oak_planks", at=[1, 65, 1]))
        record = RECORD | {"base_box": [0, 64, 0, 4, 68, 4], "chests_before": {"2 64 2": {"bread": 6}},
                           "chests_after": {"2 64 2": {"bread": 2}}}
        gates = critic.judge_trip(record, trip, {}).gates
        self.assertFalse(gates["base_intact"])
        self.assertFalse(gates["chests_untouched"])

    def test_lag_counts_against_the_setup(self):
        verdict = critic.judge_trip(RECORD | {"tps": [19.9, 12.0]}, trip_of(Writer().walk((0, 64, 0), (1, 64, 0), 5)), {})
        self.assertFalse(verdict.setup_ok)
        self.assertFalse(verdict.passed)


class MetricsTest(unittest.TestCase):
    def test_pressing_into_a_wall_is_stuck_and_flagged(self):
        writer = Writer().walk((0, 64, 0), (2, 64, 0), 10)
        for _ in range(200):
            writer.pose(2.0, 64, 0, flags="gb").wait(1)
        trip = trip_of(writer)
        verdict = critic.judge_trip(RECORD, trip, {"stuck_seconds": {"max": 5}})
        self.assertGreater(verdict.metrics["stuck_seconds"], 6)
        self.assertIn("stuck_seconds", verdict.over)
        self.assertTrue(any("stuck" in moment.kind for moment in verdict.moments))

    def test_back_and_forth_counts_loops(self):
        writer = Writer()
        for _ in range(6):
            writer.walk((0.5, 64, 0.5), (1.5, 64, 0.5), 5).walk((1.5, 64, 0.5), (0.5, 64, 0.5), 5)
        self.assertGreaterEqual(critic.back_and_forth(trip_of(writer).ticks()), 10)

    def test_a_long_drop_is_a_fall(self):
        writer = Writer().pose(0, 70, 0).wait(1)
        writer.walk((0, 70, 0), (0, 64, 0), 10, flags="")
        writer.wait(1).pose(0, 64, 0)
        self.assertEqual(len(critic.falls(trip_of(writer).ticks())), 1)

    def test_standing_around_with_nothing_happening_is_idle(self):
        writer = Writer().pose(0, 64, 0, driven=False).wait(30 * 20).pose(0, 64, 0, driven=False)
        writer.wait(1).pose(1, 64, 0)
        self.assertGreaterEqual(critic.metrics(trip_of(writer), RECORD)["idle_seconds"], 29)

    def test_failing_the_same_way_twice_is_repeated(self):
        writer = Writer()
        for _ in range(3):
            writer.event("trouble", why="walk gave up", about={"focus": [1, 2, 3]}).wait(5)
        self.assertEqual(critic.repeated_failures(trip_of(writer)), 2)

    def test_limits_come_from_good_runs(self):
        good = [{"stuck_seconds": value} for value in (1, 2, 2, 3, 4, 10)]
        limits = critic.calibrate(good, {"stuck_seconds": {"max": 20, "floor": 5}, "falls": {"max": 2}})
        self.assertEqual(limits["stuck_seconds"]["max"], 8.75)
        self.assertEqual(limits["falls"], {"max": 2})


class MomentsTest(unittest.TestCase):
    def test_close_moments_merge_and_only_the_worst_are_kept(self):
        trip = trip_of(Writer().walk((0, 64, 0), (100, 64, 0), 4000))
        found = [critic.Moment("bump", 200 + 100 * index, 210 + 100 * index) for index in range(20)]
        kept = critic.worst(critic.merge(found, trip))
        self.assertLessEqual(len(kept), critic.MOST)
        self.assertTrue(all(moment.end - moment.start <= critic.LONGEST for moment in kept))

    def test_a_page_has_the_body_and_the_blocks(self):
        writer = Writer().area((-7, 62, -7)).walk((0.5, 64, 0.5), (3.5, 64, 0.5), 60)
        trip = trip_of(writer)
        text = pages.page(trip, RECORD, critic.Moment("bump", trip.start, trip.end, "test"), 1, 1)
        self.assertIn("height 63 (the ground under the feet)", text)
        self.assertIn("key: a grass_block", text)
        self.assertIn("fwd +1.0", text)


class ScoreTest(unittest.TestCase):
    def test_wilson_range_is_wide_for_few_trips(self):
        low, high = grade.wilson(3, 3)
        self.assertLess(low, 0.5)
        self.assertEqual(high, 1.0)

    def test_a_run_folder_grades_into_a_report(self):
        with tempfile.TemporaryDirectory() as folder:
            run = Path(folder)
            (run / "t1.jsonl").write_text(Writer().walk((0, 64, 0), (10, 64, 0), 40).text())
            (run / "t1.json").write_text(json.dumps(RECORD | {"trace": "t1.jsonl"}))
            (run / "t2.json").write_text(json.dumps({"id": "t2", "scenario": "chop", "sector": "Gathering",
                                                     "status": "skipped", "probe_met": False}))
            verdicts = grade.grade(run, None, {})
            self.assertEqual([verdict["passed"] for verdict in verdicts], [True, False])
            self.assertIn("| Gathering | 1/1 |", (run / "report.md").read_text())

    def test_kappa_is_zero_for_chance_and_one_for_agreement(self):
        self.assertEqual(labels.kappa([("a", "a"), ("b", "b")]), 1.0)
        self.assertEqual(labels.kappa([("a", "a"), ("a", "b"), ("b", "a"), ("b", "b")]), 0.0)


if __name__ == "__main__":
    unittest.main()
