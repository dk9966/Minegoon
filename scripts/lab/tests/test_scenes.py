"""Scenario files load, point at real catalog tasks, and turn into the commands and queries the server takes."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import yaml

from lab import scenes


class ScenesTest(unittest.TestCase):
    def test_every_scenario_loads_and_names_a_catalog_task(self):
        found = scenes.load_all()
        self.assertGreaterEqual(len(found), 20)
        catalog = {task["id"]: task for task in yaml.safe_load((scenes.DATA / "catalog.yaml").read_text())["tasks"]}
        for scenario in found:
            self.assertIn(scenario.catalog, catalog, scenario.id)
            self.assertEqual(catalog[scenario.catalog]["hands"], "tools", scenario.id)
            self.assertEqual(scenario.site.target is None, not scenario.site.needs, scenario.id)

    def test_a_base_builds_from_its_spot_and_fills_its_chest(self):
        house = next(scenario.base for scenario in scenes.load_all() if scenario.base and scenario.base.id == "oak-house")
        commands = house.commands(100, 64, 200)
        self.assertEqual(commands[0][0], "fill")
        self.assertIn(["setblock", *map(str, house.chest_spots(100, 64, 200)[0]), "chest[facing=north]"], commands)
        self.assertTrue(any(command[:2] == ["item", "replace"] and "minecraft:oak_log" in command
                            for command in commands))
        x1, _, _, x2, _, _ = house.extent(100, 64, 200)
        self.assertEqual((x1, x2), (100 + house.box[0], 100 + house.box[3]))

    def test_the_site_query_uses_the_plugins_names(self):
        need = scenes.Need("oak", blocks=("#oak_logs",), at_least=40, near=24, far=120, inside_at_most=0)
        self.assertEqual(need.query()["atLeast"], 40)
        self.assertEqual(need.query()["insideAtMost"], 0)

    def test_stages_are_quarters_of_the_goal(self):
        self.assertEqual([stage["oak_log"] for stage in scenes.Probe(holds={"oak_log": 64}).stages()], [16, 32, 48, 64])

    def test_a_bad_file_is_refused_with_its_name(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "broken.yaml"
            path.write_text("id: broken\nask: {get: 3}\n")
            with self.assertRaises(scenes.SceneError) as caught:
                scenes.load(path, {})
            self.assertIn("broken", str(caught.exception))


if __name__ == "__main__":
    unittest.main()
