package dev.minegoon.trips;

/** Controlled descent to mining depth: short stair legs, never long blind drops. */
public final class DepthDescentPolicy {

    public static final int STAIR_LEG = 10;
    public static final int MAX_STAIR_LEG = 12;
    /** How many search moves may fail to deepen before a mined stair leg. */
    public static final int CAVE_ATTEMPTS_BEFORE_STAIRS = 4;

    private DepthDescentPolicy() {
    }

    public static int stairSteps(int feetY, int targetY) {
        int need = feetY - targetY;
        if (need <= 0) {
            return 0;
        }
        if (need <= MAX_STAIR_LEG) {
            return need;
        }
        return STAIR_LEG;
    }
}