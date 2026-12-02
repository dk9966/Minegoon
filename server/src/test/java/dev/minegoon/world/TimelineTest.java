package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.world.Timeline.Frame;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TimelineTest {

    private static final Pos LEVER = new Pos(0, 64, 0);
    private static final Pos LAMP = new Pos(1, 64, 0);

    @Test
    void aLeverLightingALampShowsTheTickEachChangedOn() {
        List<Frame> frames = List.of(
            frame(0, "lever[face=floor,facing=north,powered=false]", "redstone_lamp[lit=false]"),
            frame(0, "lever[face=floor,facing=north,powered=true]", "redstone_lamp[lit=false]"),
            frame(1, "lever[face=floor,facing=north,powered=true]", "redstone_lamp[lit=true]"),
            frame(2, "lever[face=floor,facing=north,powered=true]", "redstone_lamp[lit=true]"));
        assertEquals("""
            Watched 2 ticks (20 to a second). Changes:
            tick 0: lever at 0 64 0 powered=true
            tick 1: redstone_lamp at 1 64 0 lit=true""", Timeline.describe(frames));
    }

    @Test
    void aBlockThatBecomesAnotherIsGivenWhole() {
        assertEquals("piston_head[facing=up] at 0 64 0 (was air)", Timeline.change(LEVER, "air", "piston_head[facing=up]"));
    }

    @Test
    void aClockIsToldByItsBeat() {
        List<Frame> frames = new ArrayList<>();
        for (int tick = 0; tick <= 200; tick++) {
            boolean on = tick / 2 % 2 == 1;
            frames.add(frame(tick, "observer[facing=east,powered=" + on + "]", "redstone_lamp[lit=" + on + "]"));
        }
        String text = Timeline.describe(frames);
        assertEquals(Timeline.MAX_LINES + 3, text.lines().count(), text);
        assertEquals("...and changes on 60 more ticks.", text.lines().toList().get(Timeline.MAX_LINES + 1));
        assertEquals("Repeating: observer at 0 64 0 every 4 ticks; redstone_lamp at 1 64 0 every 4 ticks.",
            text.lines().toList().getLast());
    }

    @Test
    void beatsAreListedWestToEastWhicheverStartedFirst() {
        List<Frame> frames = new ArrayList<>();
        for (int tick = 0; tick <= 30; tick++) {
            boolean on = tick / 2 % 2 == 1;
            frames.add(frame(tick, "observer[facing=east,powered=" + (on && tick >= 8) + "]", "redstone_lamp[lit=" + on + "]"));
        }
        assertEquals("Repeating: observer at 0 64 0 every 4 ticks; redstone_lamp at 1 64 0 every 4 ticks.",
            Timeline.describe(frames).lines().toList().getLast());
    }

    @Test
    void aBeatIsReadFromTheEndSoAnUnevenStartDoesNotHideIt() {
        assertEquals(Optional.of(6), Timeline.rhythm(List.of(2, 6, 12, 18)));
        assertEquals(Optional.empty(), Timeline.rhythm(List.of(6, 12, 16)));
        assertEquals(Optional.empty(), Timeline.rhythm(List.of(6, 12)));
    }

    @Test
    void nothingChangingSaysSo() {
        assertEquals("Watched 5 ticks; nothing changed.",
            Timeline.describe(List.of(frame(10, "stone", "air"), frame(15, "stone", "air"))));
    }

    private static Frame frame(int tick, String lever, String lamp) {
        Map<Pos, String> blocks = new LinkedHashMap<>();
        blocks.put(LEVER, lever);
        blocks.put(LAMP, lamp);
        return new Frame(tick, blocks);
    }
}
