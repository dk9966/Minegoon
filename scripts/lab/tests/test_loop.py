"""The fix loop's rules, and whole turns on a scratch repository with a fake bench and a shell-command fixer."""

from __future__ import annotations

import subprocess
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from lab import loop

SETTINGS = loop.Settings.load()


def verdict(trip: str, passed: bool, pattern: str | None = None, sector: str = "gathering") -> dict:
    judged = {"pattern": {"pattern": pattern}, "part": {"part": "body"},
              "mistake": {"remedy": "drop_down", "instead": "step off the leaves onto the grass"}}
    moments = [{"kind": "trouble", "judge": judged}] if pattern else []
    return {"id": trip, "passed": passed, "over": {}, "moments": moments, "sector": sector, "setup_ok": True}


class RulesTest(unittest.TestCase):
    def test_the_largest_group_wins_and_setup_groups_are_skipped(self):
        courses = [{"id": "c1", "origin": {"moment": {"pattern": "canopy_trap", "part": "body", "remedy": "break_out",
                                                      "instead": "break the leaves underfoot"}}}]
        verdicts = [(Path("run"), verdict("t1", False, "canopy_trap")), (Path("run"), verdict("t2", False, "lag")),
                    (Path("run"), verdict("t3", False, "lag")), (Path("run"), verdict("t4", False, "lag")),
                    (Path("run"), verdict("t5", False, "canopy_trap"))]
        group = loop.pick_group(courses, verdicts, ("lag",))
        self.assertEqual((group.pattern, group.part, group.remedy, group.size), ("canopy_trap", "body", "drop_down", 3))
        self.assertEqual(group.advice, ("break the leaves underfoot", "step off the leaves onto the grass"))
        self.assertIsNone(loop.pick_group(courses, verdicts, ("lag",), {"canopy_trap"}))

    def test_the_prompt_says_what_the_judge_says_the_helper_should_have_done(self):
        group = loop.Group("canopy_trap", "body", "drop_down", ("step off the leaves onto the grass",), ("c1",), ())
        text = loop.prompt(group, 1, "", SETTINGS, loop.Taxonomy.load())
        self.assertIn("by the judge: drop_down: step off and take the fall", text)
        self.assertIn("    - step off the leaves onto the grass", text)

    def test_graders_and_lab_data_are_refused_but_the_journal_is_not(self):
        changed = ["lab/journal.md", "server/src/Main.java", "scripts/lab/critic.py", "lab/limits.yaml"]
        self.assertEqual(loop.refused(changed, SETTINGS.protected, SETTINGS.journal),
                         ["scripts/lab/critic.py", "lab/limits.yaml"])

    def test_a_sector_is_worse_only_past_its_noise(self):
        before = {"gathering": [4, 5], "animals": [3, 5]}
        after = {"gathering": [3, 5], "animals": [1, 5]}
        self.assertEqual(loop.worse_sectors(before, after, {"gathering": 1}), ["animals"])
        self.assertEqual(loop.control_noise(before, after, {"animals": 1}), {"gathering": 1, "animals": 2})

    def test_a_course_that_passed_must_still_pass(self):
        self.assertEqual(loop.broken_courses({"a": True, "b": False}, {"a": False, "b": True}), ["a"])

    def test_the_budget_resets_each_day(self):
        state = loop.State(day="2026-12-03", changes=12)
        self.assertIsNotNone(state.over_budget(SETTINGS.budget))
        state.new_day("2026-12-04")
        self.assertIsNone(state.over_budget(SETTINGS.budget))


class FakeBench:
    def __init__(self, own: bool, sectors_passed: int = 2):
        self.own, self.sectors_passed = own, sectors_passed

    def failing_courses(self, passed):
        return [] if passed.get("c1") else [{"id": "c1", "origin": {"moment": {"pattern": "canopy_trap", "part": "body"}}}]

    def latest_verdicts(self):
        return []

    taxonomy = loop.Taxonomy.load()

    def build(self, worktree):
        return worktree / "plugin.jar"

    def load(self, jar):
        pass

    def play_courses(self, ids, revision, name):
        every = {"c1": self.own, "c2": True}
        return {course: passed for course, passed in every.items() if ids is None or course in ids}

    def suite(self, spec, revision, name, judge=False):
        return [verdict(f"t{index}", index < self.sectors_passed) for index in range(3)]

    def judge_last(self):
        pass

    def take_spent(self):
        return 0.0


class TurnTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.repo = Path(self.folder.name)
        for args in (["init", "-q", "-b", "lab/auto"], ["config", "user.email", "t@t"], ["config", "user.name", "t"]):
            subprocess.run(["git", *args], cwd=self.repo, check=True)
        (self.repo / "server").mkdir()
        (self.repo / "server" / "Main.java").write_text("class Main {}\n")
        subprocess.run(["git", "add", "-A"], cwd=self.repo, check=True)
        subprocess.run(["git", "commit", "-q", "-m", "start"], cwd=self.repo, check=True)

    def tearDown(self):
        self.folder.cleanup()

    def driver(self, fixer: str, bench: FakeBench) -> loop.Loop:
        settings = replace(SETTINGS, worktree=self.repo, fixer=("sh", "-c", fixer), held_out_every=99,
                           control_every=99)
        state = loop.State(courses={"c1": False, "c2": True}, sectors={"gathering": [2, 3]}, last_good="start")
        return loop.Loop(settings, state, bench)

    def log(self) -> str:
        return subprocess.run(["git", "log", "--format=%s"], cwd=self.repo, text=True, capture_output=True).stdout

    def test_a_change_that_fixes_its_course_is_kept(self):
        driver = self.driver("echo '// fixed' >> server/Main.java", FakeBench(own=True))
        driver.state.save = lambda: None
        self.assertTrue(driver.turn())
        self.assertIn("Lab change 1: canopy_trap", self.log())
        self.assertIn("// fixed", (self.repo / "server" / "Main.java").read_text())
        self.assertIn("Result: kept", (self.repo / "lab" / "journal.md").read_text())

    def test_a_change_that_does_not_help_is_put_back_and_journaled(self):
        driver = self.driver("echo '// tried' >> server/Main.java", FakeBench(own=False))
        driver.state.save = lambda: None
        driver.turn()
        self.assertNotIn("// tried", (self.repo / "server" / "Main.java").read_text())
        self.assertIn("Lab journal: change 1 on canopy_trap reverted", self.log())
        self.assertIn("did not get better", (self.repo / "lab" / "journal.md").read_text())

    def test_a_change_to_the_grader_is_refused(self):
        driver = self.driver("mkdir -p scripts/lab && echo x > scripts/lab/critic.py && echo y >> server/Main.java",
                             FakeBench(own=True))
        driver.state.save = lambda: None
        driver.turn()
        self.assertFalse((self.repo / "scripts" / "lab" / "critic.py").exists())
        self.assertIn("refused", (self.repo / "lab" / "journal.md").read_text())

    def test_a_sector_that_drops_reverts_the_change(self):
        driver = self.driver("echo '// fixed' >> server/Main.java", FakeBench(own=True, sectors_passed=0))
        driver.state.save = lambda: None
        driver.turn()
        self.assertIn("sectors got worse: gathering", (self.repo / "lab" / "journal.md").read_text())


if __name__ == "__main__":
    unittest.main()
