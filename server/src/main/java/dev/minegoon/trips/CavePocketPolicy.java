package dev.minegoon.trips;

import dev.minegoon.world.Pos;

/** Detects pacing in one small cave without finding ore. */
public final class CavePocketPolicy {

    public static final int RADIUS = 8;
    public static final int RADIUS_SQ = RADIUS * RADIUS;
    public static final int STUCK_SEARCH_MOVES = 4;

    private CavePocketPolicy() {
    }

    public static boolean inSamePocket(Pos center, Pos feet) {
        return center != null && feet.distanceSquared(center) <= RADIUS_SQ;
    }

    public static boolean exhausted(int movesInPocket) {
        return movesInPocket >= STUCK_SEARCH_MOVES;
    }
}