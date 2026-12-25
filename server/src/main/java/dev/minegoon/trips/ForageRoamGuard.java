package dev.minegoon.trips;

import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;

/** Detects animal search loops that stop moving on one shore patch. */
public final class ForageRoamGuard {

    private Pos last;
    private long stillSinceMs = System.currentTimeMillis();

    public void note(Pos feet) {
        noteAt(feet, System.currentTimeMillis());
    }

    void noteAt(Pos feet, long nowMs) {
        if (last == null || !last.equals(feet)) {
            last = feet;
            stillSinceMs = nowMs;
        }
    }

    public boolean stalled(long nowMs, long maxStillMs) {
        return last != null && nowMs - stillSinceMs >= maxStillMs;
    }

    /** After a failed break-out walk, wait another full stall window before retrying. */
    public void resetStallClock(long nowMs) {
        stillSinceMs = nowMs;
    }

    /** Walk onto fresh ground when a roam search has not moved for too long. */
    public static boolean breakShoreStalemate(Pos feet, dev.minegoon.actions.Mover mover,
                                            dev.minegoon.actions.Checkpoint checkpoint) {
        int sx = feet.x() >= 0 ? 1 : -1;
        return mover.walk(Goal.away(feet, sx, 0, 28), checkpoint)
            || mover.walk(Goal.away(feet, 0, 1, 28), checkpoint);
    }
}