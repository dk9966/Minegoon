package dev.minegoon.trips;

/** When mined stairs hit a blocked cell, try dig-down then horizontal sidesteps. */
public final class TunnelerStairObstaclePolicy {

    public static final int CARDINAL_HEADINGS = 4;
    public static final int MAX_SIDESTEP_STRIDE = 3;

    private TunnelerStairObstaclePolicy() {
    }

    public static boolean recoverAfterFullCardinalCycle(int failedTurns) {
        return failedTurns >= CARDINAL_HEADINGS;
    }

    public static boolean tryDigDownOnRecovery(int rise) {
        return rise < 0;
    }
}