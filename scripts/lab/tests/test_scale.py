"""Variants of scenarios, and how the fleet deals scenarios out to machines."""

from __future__ import annotations

import unittest

from lab import fleet, scenes


class VariantsTest(unittest.TestCase):
    def setUp(self):
        self.every = {scenario.id: scenario for scenario in scenes.load_all(variants=True)}

    def test_variants_follow_their_scenario_and_are_off_by_default(self):
        self.assertIn("chop-oak-64~far", self.every)
        self.assertFalse(any(scenario.variant for scenario in scenes.load_all()))

    def test_an_overlay_merges_needs_by_name_and_replaces_the_probe(self):
        far, never = self.every["chop-oak-64~far"], self.every["chop-oak-64~unobtainable"]
        oak = far.site.needs[0]
        self.assertEqual((oak.near, oak.far, oak.at_least, oak.blocks), (120, 260, 250, ("oak_log",)))
        self.assertTrue(never.probe.impossible)
        self.assertEqual(never.probe.holds, {})
        self.assertEqual(never.ask.get, (1, "bedrock"))
        self.assertEqual(never.site, self.every["chop-oak-64"].site)

    def test_a_metamorphic_variant_keeps_the_probe(self):
        said = self.every["chop-oak-64~said"]
        self.assertEqual(said.ask.say, "get me 64 oak logs")
        self.assertEqual(said.probe.holds, {"oak_log": 64})


class FleetTest(unittest.TestCase):
    def test_longest_first_to_whoever_is_free_soonest(self):
        every = {scenario.id: scenario for scenario in scenes.load_all()}
        picked = [every[name] for name in ("chop-oak-64", "crafting-table", "strip-mine-diamond", "stone-axe-held")]
        hosts = [fleet.Host("big", "lab@a", "/r", lanes=3), fleet.Host("small", "lab@b", "/r", lanes=1)]
        shares = fleet.shard(picked, hosts, ["minegoon"], 1)
        self.assertEqual(sorted(sum(shares.values(), [])), sorted(scenario.id for scenario in picked))
        self.assertIn("strip-mine-diamond", shares["big"])

    def test_the_remote_command_reads_secrets_from_input_not_arguments(self):
        command = fleet.remote_command(fleet.Host("a", "lab@a", "/home/lab/minegoon"), "abc123", ["clay-32"],
                                       "run-a", ["minegoon"], 1, ["OPENROUTER_API_KEY"])
        self.assertTrue(command.startswith("IFS= read -r OPENROUTER_API_KEY; export OPENROUTER_API_KEY;"))
        self.assertIn("git checkout -q abc123", command)
        self.assertIn("scripts/test-loop.sh run clay-32 --name run-a --seed minegoon --repeats 1", command)


if __name__ == "__main__":
    unittest.main()
