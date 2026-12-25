package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthDescentCaveFloorTest {

    @Test
    void undergroundRejectsHighCaveTargets() {
        int floor = 13;
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowedForDescent(13, 71, floor));
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowedForDescent(13, 18, floor));
    }

    @Test
    void undergroundAbortsExcessiveClimb() {
        assertTrue(DepthDescentPolicy.shouldAbortCaveClimb(13, 71));
        assertFalse(DepthDescentPolicy.shouldAbortCaveClimb(13, 20));
    }
}