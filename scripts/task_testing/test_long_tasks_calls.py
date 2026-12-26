#!/usr/bin/env python3
import sys
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from long_tasks import enrich_calls, format_tool_call


class ToolCallFormatTest(unittest.TestCase):
    def test_format_includes_observed_and_duration(self) -> None:
        line = format_tool_call(
            {
                "tool": "bridge_gap",
                "args": '{"length": 5}',
                "ok": False,
                "duration_ms": 1200,
                "observed": "not allowed to break stone",
            }
        )
        self.assertIn("bridge_gap", line)
        self.assertIn("failed", line)
        self.assertIn("1200ms", line)
        self.assertIn("not allowed", line)

    def test_enrich_preserves_fields(self) -> None:
        rows = enrich_calls([{"tool": "finish", "args": "{}", "ok": True, "observed": "Done.", "duration_ms": 3}])
        self.assertEqual(rows[0]["observed"], "Done.")
        self.assertEqual(rows[0]["duration_ms"], 3)


if __name__ == "__main__":
    unittest.main()