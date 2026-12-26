package dev.minegoon.trips;

/** When mined stairs hit a blocked cell, try dig-down then horizontal sidesteps. */
public final class TunnelerStairObstaclePolicy {

    public static final int CARDINAL_HEADINGS = 4;
    /** Sequential one-block sidesteps along one cardinal (Mover.stepTo is neighbours only). */
    public static final int MAX_SIDESTEP_STRIDE = 2;
    public static final int MAX_RECOVERIES_WITHOUT_Y_PROGRESS = 3;

    private TunnelerStairObstaclePolicy() {
    }

    public static boolean recoverAfterFullCardinalCycle(int failedTurns) {
        return failedTurns >= CARDINAL_HEADINGS;
    }

    public static boolean tryDigDownOnRecovery(int rise) {
        return rise < 0;
    }

    public static boolean recoveryCapExceeded(int recoveriesWithoutYProgress) {
        return recoveriesWithoutYProgress >= MAX_RECOVERIES_WITHOUT_Y_PROGRESS;
    }

    /** True when feet moved toward the stair target on this recovery or step. */
    public static boolean yProgressedTowardTarget(int rise, int yBefore, int yAfter) {
        if (rise < 0) {
            return yAfter < yBefore;
        }
        if (rise > 0) {
            return yAfter > yBefore;
        }
        return false;
    }

    /**
     * After a recovery that did not change y toward the target, increment; otherwise reset to zero.
     */
    public static int nextRecoveriesWithoutYProgress(int current, int rise, int yBefore, int yAfter) {
        if (yProgressedTowardTarget(rise, yBefore, yAfter)) {
            return 0;
        }
        return current + 1;
    }
}