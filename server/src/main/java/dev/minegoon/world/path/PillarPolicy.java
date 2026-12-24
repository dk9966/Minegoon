package dev.minegoon.world.path;

/** When routes may include vertical pillar steps. */
public final class PillarPolicy {

    /** Few cobble picked up on the way are not enough to reach a ceiling ore. */
    public static final int MIN_PLACE_BLOCKS = 4;

    private PillarPolicy() {
    }

    public static boolean allowPillars(int placeBlocks, boolean goalAllows, boolean avoidPillar) {
        return placeBlocks >= MIN_PLACE_BLOCKS && goalAllows && !avoidPillar;
    }
}