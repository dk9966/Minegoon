package dev.minegoon.trips;

/** Tracks cave descent progress so upward bounces do not erase the deepest y reached. */
final class DepthDescentProgress {

    private int bestY;
    private int withoutProgress;

    DepthDescentProgress(int startFeetY) {
        this.bestY = startFeetY;
    }

    int bestY() {
        return bestY;
    }

    int withoutProgress() {
        return withoutProgress;
    }

    /**
     * Call after a cave search move. Resets the stall counter only when feet reach
     * a new deepest y; shallow bounces do not count as progress.
     */
    void noteCaveMove(int afterFeetY) {
        if (afterFeetY < bestY) {
            bestY = afterFeetY;
            withoutProgress = 0;
        } else {
            withoutProgress++;
        }
    }

    void resetStallAfterStairs() {
        withoutProgress = 0;
    }

    void clearStallForMinedMode() {
        withoutProgress = 0;
    }

    boolean shouldLockMinedDescent(int feetY) {
        return withoutProgress >= DepthDescentPolicy.caveAttemptsBeforeStairs(feetY);
    }
}