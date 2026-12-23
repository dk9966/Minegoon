#!/usr/bin/env python3
"""Unit tests for infra/agents/run-task-pass.sh argument forwarding."""
import subprocess
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SCRIPT = REPO / "infra/agents/run-task-pass.sh"


class RunTaskPassTest(unittest.TestCase):
    def test_extra_args_embedded_for_systemd_subshell(self) -> None:
        text = SCRIPT.read_text()
        self.assertIn("quoted_extra", text)
        cmd = text.split("run_tests_cmd", 1)[1]
        self.assertNotIn("${EXTRA[@]}", cmd)
        self.assertIn("run_tests_cmd", text)

    def test_printf_extra_quoting(self) -> None:
        proc = subprocess.run(
            ["bash", "-c", 'EXTRA=(--group general-suite); printf " %q" "${EXTRA[@]}"'],
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("general-suite", proc.stdout.strip())


if __name__ == "__main__":
    unittest.main()