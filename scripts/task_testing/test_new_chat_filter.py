#!/usr/bin/env python3
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from long_tasks import new_chat  # noqa: E402


class NewChatFilterTest(unittest.TestCase):
    def test_keeps_angle_bracket_say_lines_only(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            data = Path(tmp)
            logs = data / "logs"
            logs.mkdir()
            log = logs / "latest.log"
            log.write_text(
                "[Server thread/INFO]: <Builder> Here you go: 4 oak_log.\n"
                "[Server thread/INFO]: Builder failed to mine stone at 1 64 2\n"
                "[Server thread/INFO]: [minegoon.harness] [harness] check:crop_plot\n",
                encoding="utf-8",
            )
            chat = new_chat(data, 0, "Builder")
        self.assertEqual(1, len(chat))
        self.assertIn("Here you go", chat[0])


if __name__ == "__main__":
    unittest.main()