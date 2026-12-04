package dev.minegoon.lab;

import dev.minegoon.MainThread;
import dev.minegoon.actions.Mover;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.path.Path;
import dev.minegoon.world.path.Step;
import java.util.Set;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Measures a walk without walking it: the helper's own route search, given a
 * longer think than a walk gets, leg after leg from one block to another. A
 * critic compares the length walked with this, the way a navigation benchmark
 * divides by the shortest path. Worker thread.
 */
public final class Survey {

    private static final int MAX_LEGS = 24;
    private static final long LEG_MILLIS = 3000;
    /** Around a leg, the margin of chunks held loaded; the route search reads a little past its ends. */
    private static final int MARGIN = 32;
    private static final int LEG = 96;

    /** {@code ticks} is the route's cost as the search prices it; {@code blocks} its length. */
    public record Measure(int[] from, int[] to, boolean complete, long ticks, double blocks, int legs) {
    }

    private final MainThread main;
    private final Plugin plugin;
    private final Mover mover;

    public Survey(MainThread main, Plugin plugin, Mover mover) {
        this.main = main;
        this.plugin = plugin;
        this.mover = mover;
    }

    /** With {@code reach}, to where the helper could hit the block, the way a gather ends; else to stand on it. */
    public Measure measure(World world, Pos from, Pos to, boolean reach) {
        Goal goal = reach ? Goal.reach(to) : Goal.near(to, 1.5);
        Pos at = from;
        double ticks = 0;
        double blocks = 0;
        int legs = 0;
        boolean complete = false;
        while (legs < MAX_LEGS && !complete) {
            Pos end = toward(at, to);
            try (Loaded ignored = Loaded.chunks(main, plugin, world, Loaded.around(
                Math.min(at.x(), end.x()) - MARGIN, Math.min(at.z(), end.z()) - MARGIN,
                Math.max(at.x(), end.x()) + MARGIN, Math.max(at.z(), end.z()) + MARGIN))) {
                Path leg = mover.route(at, goal, Set.of(), false, LEG_MILLIS);
                if (leg == null || leg.steps().isEmpty()) {
                    break;
                }
                legs++;
                ticks += leg.cost();
                for (Step step : leg.steps()) {
                    blocks += Math.sqrt(step.from().distanceSquared(step.to()));
                }
                at = leg.end();
                complete = leg.complete();
            }
        }
        return new Measure(Trace.at(from), Trace.at(to), complete, Math.round(ticks), Math.round(blocks * 10) / 10.0,
            legs);
    }

    private static Pos toward(Pos at, Pos to) {
        double distance = Math.hypot(to.x() - at.x(), to.z() - at.z());
        if (distance <= LEG) {
            return to;
        }
        double scale = LEG / distance;
        return new Pos(at.x() + (int) ((to.x() - at.x()) * scale), to.y(), at.z() + (int) ((to.z() - at.z()) * scale));
    }
}
