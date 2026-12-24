package dev.minegoon.actions;

import dev.minegoon.world.Pos;
import java.util.function.Supplier;

/** Wall-clock and pacing limits so walks cannot run for many minutes. */
public final class WalkBudget {

    public static final long DEFAULT_WALK_MS = 90_000;
    public static final long PROSPECT_WALK_MS = 30_000;
    public static final int POCKET_RADIUS_SQ = 8 * 8;
    public static final long POCKET_STALL_MS = 30_000;

    private WalkBudget() {
    }

    /** Wraps a checkpoint for {@link Prospector} target walks. */
    public static Checkpoint prospect(Checkpoint outer, Pos startFeet, Supplier<Pos> feet) {
        return guarding(outer, startFeet, feet, PROSPECT_WALK_MS);
    }

    public static Checkpoint guarding(Checkpoint outer, Pos startFeet, Supplier<Pos> feet, long budgetMs) {
        long deadline = System.currentTimeMillis() + budgetMs;
        Pos[] pocket = {startFeet};
        long[] lastEscape = {System.currentTimeMillis()};
        return () -> {
            outer.check();
            long now = System.currentTimeMillis();
            if (now > deadline) {
                throw new WalkStall("walk time budget");
            }
            Pos here = feet.get();
            if (here.distanceSquared(pocket[0]) > POCKET_RADIUS_SQ) {
                pocket[0] = here;
                lastEscape[0] = now;
            } else if (now - lastEscape[0] >= POCKET_STALL_MS) {
                throw new WalkStall("pacing in place");
            }
        };
    }

    /** Aborts a walk when time runs out or the body paces in one small area. */
    public static final class WalkStall extends ActionFailed {
        public WalkStall(String reason) {
            super("walk stalled: " + reason);
        }
    }
}