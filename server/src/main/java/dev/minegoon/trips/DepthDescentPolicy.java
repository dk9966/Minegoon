package dev.minegoon.trips;

/** Controlled descent to mining depth: short stair legs, never long blind drops. */
public final class DepthDescentPolicy {

    public static final int STAIR_LEG = 24;
    public static final int MAX_STAIR_LEG = 24;
    /** Never path a cave walk to a floor more than this far straight below the feet. */
    public static final int MAX_CAVE_WALK_DROP = 14;
    /** Below this feet y, cap how far a single cave walk may drop; at the surface, enter any mouth. */
    public static final int CAVE_DROP_CAP_BELOW_Y = 45;
    /** How many search moves may fail to deepen before a mined stair leg. */
    public static final int CAVE_ATTEMPTS_BEFORE_STAIRS = 2;
    /** Prefer extra cave walks while still high before locking mined stairs. */
    public static final int SHALLOW_CAVE_PREFER_Y = 35;
    public static final int SHALLOW_CAVE_ATTEMPTS_BEFORE_STAIRS = 8;
    /** Below this feet y, an upward cave walk locks straight into mined stairs. */
    public static final int UNDERGROUND_MINED_Y = 30;
    /** Feet y gain from one cave move that forces mined descent when underground. */
    public static final int UNDERGROUND_CAVE_CLIMB_LIMIT = 4;
    /** While the deepest cave floor is at or below this, upward cave routes are capped. */
    public static final int DESCENT_UNDERGROUND_BEST_Y = 40;
    /** Apply upward cave caps when feet are at or below this (underground mid-levels). */
    public static final int CAVE_UPWARD_CAP_FEET_Y = 40;
    /** Max target feet y above {@link #descentFloorY} for a controlled cave walk. */
    public static final int MAX_CAVE_TARGET_ABOVE_FLOOR = 6;
    /** Abort an in-progress cave walk when feet climb farther above the descent floor. */
    public static final int MAX_CAVE_CLIMB_ABOVE_FLOOR = 8;
    /** Below this feet y, one failed cave move should yield to mined stairs. */
    public static final int DEEP_UNDERGROUND_STAIRS_Y = -20;

    private DepthDescentPolicy() {
    }

    /** Deepest y reached for cap checks: never treat a shallow floor as current depth. */
    public static int effectiveDescentFloor(int descentFloorY, int feetY) {
        return Math.min(descentFloorY, feetY);
    }

    public static boolean appliesUpwardCaveCap(int descentFloorY, int feetY) {
        int floor = effectiveDescentFloor(descentFloorY, feetY);
        return floor <= DESCENT_UNDERGROUND_BEST_Y || feetY <= CAVE_UPWARD_CAP_FEET_Y;
    }

    public static boolean shouldLockMinedAfterCaveClimb(int beforeFeetY, int afterFeetY) {
        return beforeFeetY < UNDERGROUND_MINED_Y && afterFeetY > beforeFeetY + UNDERGROUND_CAVE_CLIMB_LIMIT;
    }

    public static int caveAttemptsBeforeStairs(int feetY) {
        if (feetY > SHALLOW_CAVE_PREFER_Y) {
            return SHALLOW_CAVE_ATTEMPTS_BEFORE_STAIRS;
        }
        return CAVE_ATTEMPTS_BEFORE_STAIRS;
    }

    public static boolean caveWalkTargetAllowed(int feetY, int targetY) {
        if (feetY >= CAVE_DROP_CAP_BELOW_Y) {
            return true;
        }
        return feetY - targetY <= MAX_CAVE_WALK_DROP;
    }

    public static boolean caveWalkTargetAllowedForDescent(int feetY, int targetY, int descentFloorY) {
        if (!caveWalkTargetAllowed(feetY, targetY)) {
            return false;
        }
        if (feetY > SHALLOW_CAVE_PREFER_Y && targetY > feetY) {
            return false;
        }
        int floor = effectiveDescentFloor(descentFloorY, feetY);
        if (appliesUpwardCaveCap(descentFloorY, feetY) && targetY > floor + MAX_CAVE_TARGET_ABOVE_FLOOR) {
            return false;
        }
        return true;
    }

    public static boolean caveClimbTooHigh(int descentFloorY, int feetY) {
        int floor = effectiveDescentFloor(descentFloorY, feetY);
        return appliesUpwardCaveCap(descentFloorY, feetY)
            && feetY > floor + MAX_CAVE_CLIMB_ABOVE_FLOOR;
    }

    public static boolean shouldForceMinedStairsAfterCave(int feetY, int beforeY, int afterY, int stallMoves) {
        if (feetY > DEEP_UNDERGROUND_STAIRS_Y) {
            return false;
        }
        return afterY >= beforeY || stallMoves >= 1;
    }

    public static boolean shouldAbortCaveClimb(int descentFloorY, int afterFeetY) {
        return caveClimbTooHigh(descentFloorY, afterFeetY);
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