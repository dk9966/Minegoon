package dev.minegoon.trips;

import dev.minegoon.world.Pos;

/** Break out of local jungle vines by roaming after repeated skips on one tile. */
public final class LogGatherStuckPolicy {

    public static final int SAME_SPOT_SKIP_LIMIT = 3;

    private LogGatherStuckPolicy() {
    }

    public static boolean sameStandingCell(Pos previous, Pos current) {
        if (previous == null || current == null) {
            return false;
        }
        return previous.x() == current.x()
            && previous.y() == current.y()
            && previous.z() == current.z();
    }

    public static boolean forceProspectAfterSkips(int consecutiveSameSpotSkips, boolean madeInventoryProgress) {
        return consecutiveSameSpotSkips >= SAME_SPOT_SKIP_LIMIT && !madeInventoryProgress;
    }

    public static final class Tracker {

        private Pos streakFeet;
        private int consecutiveSameSpotSkips;
        private int itemsAtStreakStart;

        public void onProgress(int items) {
            consecutiveSameSpotSkips = 0;
            streakFeet = null;
            itemsAtStreakStart = items;
        }

        /** @return true when a prospect/relocation was triggered */
        public boolean onSkip(Pos feet, int items, Runnable relocate) {
            if (items > itemsAtStreakStart) {
                onProgress(items);
                return false;
            }
            if (sameStandingCell(streakFeet, feet)) {
                consecutiveSameSpotSkips++;
            } else {
                streakFeet = feet;
                consecutiveSameSpotSkips = 1;
                itemsAtStreakStart = items;
            }
            if (!forceProspectAfterSkips(consecutiveSameSpotSkips, items > itemsAtStreakStart)) {
                return false;
            }
            relocate.run();
            consecutiveSameSpotSkips = 0;
            streakFeet = null;
            return true;
        }
    }
}