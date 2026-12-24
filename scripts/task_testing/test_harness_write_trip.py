#!/usr/bin/env python3
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from long_tasks import Task, Lane, attach_harness_verify, write_trip  # noqa: E402


def minimal_trip_record(events: list[dict]) -> dict:
    return {
        "task": "general-crop-plant",
        "repeat": 9,
        "worker": "run_a",
        "outcome": "done",
        "seconds": 120,
        "deaths": 0,
        "model_calls": 4,
        "reason": None,
        "stood_still": "",
        "inventory": {"wheat_seeds": 12},
        "chat": [],
        "events": events,
        "samples": [
            {
                "at": 0,
                "block": [0, 64, 0],
                "health": 20,
                "food": 20,
                "tps": "20.0",
            }
        ],
        "calls": [],
        "problem": "",
        "harness_checks": ["crop_plot"],
    }


class HarnessWriteTripTest(unittest.TestCase):
    def test_attach_harness_verify_pass_includes_detail(self) -> None:
        lane = Lane(name="run_a", helper="Builder", data=Path("/tmp/unused"), jobs=[])
        task = Task(
            id="general-crop-plant",
            count=0,
            item="wheat",
            timeout=150,
            harness_verify="crop_plot",
        )
        record: dict = {"events": [], "chat": [], "harness_checks": []}
        ok_text = "Harness check OK: crop_plot"
        with mock.patch("long_tasks.rcon", return_value=mock.Mock(stdout=ok_text, stderr="")):
            with mock.patch("long_tasks.harness_checks_in_log", return_value=[]):
                with mock.patch("long_tasks.new_chat", return_value=[]):
                    with mock.patch("long_tasks.time.sleep"):
                        attach_harness_verify(record, task, lane, 0)
        self.assertEqual(len(record["events"]), 1)
        event = record["events"][0]
        self.assertEqual(event["kind"], "harness_check_pass")
        self.assertEqual(event["id"], "crop_plot")
        self.assertIn("crop_plot", event["detail"])

    def test_write_trip_survives_harness_check_pass_without_detail_key(self) -> None:
        events = [{"kind": "harness_check_pass", "id": "crop_plot"}]
        record = minimal_trip_record(events)
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            write_trip(out, record)
            text = (out / "general-crop-plant-r9.txt").read_text()
        self.assertIn("harness_check_pass:", text)

    def test_write_trip_writes_harness_check_pass_detail(self) -> None:
        detail = "Harness check OK: crop_plot"
        events = [{"kind": "harness_check_pass", "id": "crop_plot", "detail": detail}]
        record = minimal_trip_record(events)
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            write_trip(out, record)
            text = (out / "general-crop-plant-r9.txt").read_text()
        self.assertIn(detail, text)


if __name__ == "__main__":
    unittest.main()