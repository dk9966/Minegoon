package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Breath under water. The shortest swim from feet whose head is under water to
 * feet whose head is out of it, through cells the whole body fits in, and how
 * long a body may stay under before it has to turn for air. Nothing is dug: a
 * body short of air has no time for that.
 */
public final class Air {

    /** A player's air, in ticks under water, when the bar is full. */
    public static final int FULL = 300;
    /** Air comes back this much each tick the head is out. */
    static final int REFILL = 4;
    /** Ticks of air still left when the head comes out, whatever the swim up took. */
    public static final int SPARE = 100;
    /**
     * Blocks a full breath swims out and back with {@link #SPARE} left. Farther
     * than this from the start, along the three axes, is not looked at.
     */
    static final int REACH = (int) ((FULL - SPARE) / (2 * Costs.DIVE));
    /** Up first, so of two ways the same length the one with less turning is found. */
    private static final int[][] SIDES = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};

    private Air() {
    }

    /**
     * The feet positions to swim through, ending at one where the head breathes.
     * Empty when the head breathes already; null when no air is within reach.
     */
    public static List<Pos> way(Terrain terrain, Pos feet) {
        Map<Pos, Pos> came = new HashMap<>();
        Deque<Pos> open = new ArrayDeque<>();
        came.put(feet, feet);
        open.add(feet);
        while (!open.isEmpty()) {
            Pos at = open.poll();
            if (breathes(terrain, at)) {
                return back(came, feet, at);
            }
            for (int[] side : SIDES) {
                Pos next = at.offset(side[0], side[1], side[2]);
                if (next.manhattan(feet) <= REACH && fits(terrain, next) && came.putIfAbsent(next, at) == null) {
                    open.add(next);
                }
            }
        }
        return null;
    }

    /** Ticks the swim takes, sprint-swimming. */
    public static double ticks(List<Pos> way) {
        return way.size() * Costs.DIVE;
    }

    /** {@code air} lasts a swim of {@code ticks} with {@link #SPARE} still left at the end. */
    public static boolean lasts(double air, double ticks) {
        return air > ticks + SPARE;
    }

    /**
     * Under water for {@code under} ticks since the last breath, with {@code air}
     * left, the body could still swim back the way it came and come up with air
     * to spare, and that breath is close enough for {@link #way} to find. A route
     * that keeps to this never sets off the reflex that surfaces for air.
     */
    static boolean canTurnBack(double air, double under) {
        return under <= REACH * Costs.DIVE && lasts(air, under);
    }

    private static boolean breathes(Terrain terrain, Pos feet) {
        int head = terrain.traits(feet.x(), feet.y() + 1, feet.z());
        return has(head, PASSABLE) && !has(head, WATER);
    }

    private static boolean fits(Terrain terrain, Pos feet) {
        return has(terrain.traits(feet.x(), feet.y(), feet.z()), PASSABLE)
            && has(terrain.traits(feet.x(), feet.y() + 1, feet.z()), PASSABLE);
    }

    private static List<Pos> back(Map<Pos, Pos> came, Pos start, Pos end) {
        List<Pos> way = new ArrayList<>();
        for (Pos at = end; !at.equals(start); at = came.get(at)) {
            way.add(at);
        }
        Collections.reverse(way);
        return way;
    }
}
