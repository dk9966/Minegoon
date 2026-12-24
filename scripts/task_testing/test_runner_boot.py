"""Harness boot_lab stops an already-running lab before switching world profile."""
from __future__ import annotations

import unittest
from pathlib import Path
from unittest import mock

import long_tasks as lt
from task_testing.plans import WorldProfile
from task_testing.runner import boot_lab


class BootLabProfileSwitchTest(unittest.TestCase):
    def test_stops_previous_server_before_reboot(self) -> None:
        profile = WorldProfile(name="p", level_type="flat", allow_nether="false", allow_end=False)
        jar = Path("/tmp/fake.jar")
        lt.STARTED.append(("minegoon-lab-a", Path("/tmp/data"), None))
        with mock.patch.object(lt, "stop_started") as stop, mock.patch.object(lt, "copy_data"), mock.patch.object(
            lt, "wipe_world"
        ), mock.patch.object(lt, "copy_lane"), mock.patch.object(lt, "wipe_plugin_state"), mock.patch.object(
            lt, "restore"
        ), mock.patch.object(
            lt, "install_jar"
        ), mock.patch.object(
            lt, "sync_lab_config"
        ), mock.patch.object(
            lt, "start_server"
        ), mock.patch.object(
            lt, "wait_lanes"
        ), mock.patch(
            "task_testing.runner.ensure_harness_db"
        ), mock.patch(
            "task_testing.runner.warn_if_vision_unavailable"
        ), mock.patch(
            "task_testing.runner.merge_harness_into_lane"
        ), mock.patch(
            "task_testing.runner.export_counts", return_value=0
        ), mock.patch(
            "task_testing.runner.apply_end_policy"
        ):
            boot_lab(jar, profile)
        stop.assert_called_once()
        self.assertEqual(len(lt.STARTED), 1)
        lt.STARTED.clear()


if __name__ == "__main__":
    unittest.main()