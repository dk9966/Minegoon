import unittest

from lab import render, trace
from lab.tests.fixtures import Writer


class ReadingTest(unittest.TestCase):
    def test_a_tick_without_a_pose_holds_the_one_before(self):
        trip = trace.parse(Writer().pose(0, 64, 0).wait(15).pose(1, 64, 0).text().splitlines())
        held = trip.ticks()
        self.assertEqual(16, len(held))
        self.assertEqual(0, held[14].x)
        self.assertEqual(1, held[15].x)
        self.assertEqual(0, trip.pose_at(110).x)

    def test_a_cut_off_last_line_is_skipped(self):
        text = Writer().pose(0, 64, 0).text() + '{"t": 200, "k": "po'
        trip = trace.parse(text.splitlines())
        self.assertEqual(1, len(trip.poses))
        self.assertEqual("t1", trip.id)

    def test_area_blocks_are_x_fastest_then_z(self):
        writer = Writer()
        layer = ["0" * 225] * 5
        row = list(layer[2])
        row[3 * 15 + 2] = "1"
        layer[2] = "".join(row)
        writer.event("area", why="every", o=[10, 60, 20], n=[15, 5, 15], pal=["stone", "water"], cells=layer)
        area = trace.parse(writer.text().splitlines()).areas[0]
        self.assertEqual("water", area.block(12, 62, 23))
        self.assertEqual("stone", area.block(13, 62, 22))
        self.assertIsNone(area.block(9, 62, 23))

    def test_window_keeps_what_falls_inside(self):
        writer = Writer().walk((0, 64, 0), (10, 64, 0), 20)
        writer.event("break", b="oak_log", at=[5, 64, 1])
        trip = trace.parse(writer.text().splitlines()).window(105, 110)
        self.assertEqual(6, len(trip.poses))
        self.assertEqual([], trip.of("break"))


class RenderTest(unittest.TestCase):
    def setUp(self):
        writer = Writer().area((-7, 62, -7)).walk((0, 64, 0), (20, 64, 5), 40)
        writer.event("break", b="oak_log", at=[20, 64, 6]).event("trouble", why="stalled", about={}, at=[20, 64, 5])
        writer.walk((20, 64, 5), (30, 62, 5), 20, flags="w")
        self.trip = trace.parse(writer.text().splitlines())

    def test_the_map_draws_the_path_the_water_and_the_marks(self):
        picture = render.top_down(self.trip, focus=(30, 5))
        self.assertTrue(picture.startswith("<svg"))
        self.assertIn(render.PATH, picture)
        self.assertIn(render.WET, picture)
        self.assertIn("goal", picture)
        self.assertIn("trouble", picture)

    def test_the_side_view_spans_the_walk(self):
        picture = render.side_view(self.trip)
        self.assertIn("blocks walked", picture)

    def test_the_story_sums_up_breaks(self):
        lines = render.story(self.trip)
        self.assertTrue(lines[0].startswith("trace t1"))
        self.assertIn("broke: 1 oak_log", lines)
        self.assertTrue(any("trouble" in line for line in lines))


if __name__ == "__main__":
    unittest.main()
