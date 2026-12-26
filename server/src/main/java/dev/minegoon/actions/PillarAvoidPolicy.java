package dev.minegoon.actions;

import dev.minegoon.world.path.PillarPolicy;

/** When a failed jump-place should turn off pillars for the rest of a walk. */
public final class PillarAvoidPolicy {

    public static final int CONTROLLED_MISS_LIMIT = 3;

    private PillarAvoidPolicy() {
    }

    /**
     * Controlled pillar climbs ({@link Mover#pillarStep}) only lock avoid after
     * repeated misses or when placement stock is gone.
     */
    public static boolean lockAfterControlledMiss(int consecutiveMisses, int placeBlocks) {
        if (placeBlocks < PillarPolicy.MIN_PLACE_BLOCKS) {
            return true;
        }
        return consecutiveMisses >= CONTROLLED_MISS_LIMIT;
    }
}