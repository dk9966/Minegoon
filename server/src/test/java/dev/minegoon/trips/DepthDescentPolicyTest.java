package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthDescentPolicyTest {

    @Test
    void stairLegNeverExceedsMax() {
        assertEquals(24, DepthDescentPolicy.stairSteps(4, -54));
        assertEquals(24, DepthDescentPolicy.stairSteps(40, -54));
        assertEquals(12, DepthDescentPolicy.stairSteps(70, 58));
    }

    @Test
    void stairLegZeroWhenAlreadyDeepEnough() {
        assertEquals(0, DepthDescentPolicy.stairSteps(-55, -54));
    }

    @Test
    void cavesYieldToStairsAfterTwoStalls() {
        assertEquals(2, DepthDescentPolicy.CAVE_ATTEMPTS_BEFORE_STAIRS);
    }

    @Test
    void shallowFeetGetsMoreCaveAttemptsBeforeStairs() {
        assertEquals(8, DepthDescentPolicy.SHALLOW_CAVE_ATTEMPTS_BEFORE_STAIRS);
        assertEquals(DepthDescentPolicy.SHALLOW_CAVE_ATTEMPTS_BEFORE_STAIRS,
            DepthDescentPolicy.caveAttemptsBeforeStairs(DepthDescentPolicy.SHALLOW_CAVE_PREFER_Y + 1));
        assertEquals(DepthDescentPolicy.CAVE_ATTEMPTS_BEFORE_STAIRS,
            DepthDescentPolicy.caveAttemptsBeforeStairs(DepthDescentPolicy.SHALLOW_CAVE_PREFER_Y));
    }

    @Test
    void undergroundCaveClimbLocksMinedDescent() {
        assertTrue(DepthDescentPolicy.shouldLockMinedAfterCaveClimb(25, 30));
        assertFalse(DepthDescentPolicy.shouldLockMinedAfterCaveClimb(25, 28));
        assertFalse(DepthDescentPolicy.shouldLockMinedAfterCaveClimb(40, 50));
    }

    @Test
    void caveWalkRejectsSheerChasmTargets() {
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowed(8, -6));
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowed(8, -28));
    }

    @Test
    void surfaceAllowsDeepCaveEntrances() {
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowed(66, 12));
    }

    @Test
    void descentFloorCapsUpwardCaveTargets() {
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowedForDescent(20, 50, 13));
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowedForDescent(20, 18, 13));
    }

    @Test
    void midCaveFeetRejectClimbFromFortyThreeToFiftySix() {
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowedForDescent(43, 56, 43));
        assertTrue(DepthDescentPolicy.appliesUpwardCaveCap(13, 43));
        assertFalse(DepthDescentPolicy.appliesUpwardCaveCap(43, 43));
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowedForDescent(43, 30, 43));
    }

    @Test
    void deepFeetRejectUpwardTargetsEvenWithShallowRecordedFloor() {
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowedForDescent(-33, 13, 13));
        assertFalse(DepthDescentPolicy.caveWalkTargetAllowedForDescent(-33, 25, 13));
        assertTrue(DepthDescentPolicy.caveWalkTargetAllowedForDescent(-33, -30, 13));
    }

    @Test
    void forcesMinedStairsWhenDeepAndCaveStalls() {
        assertTrue(DepthDescentPolicy.shouldForceMinedStairsAfterCave(-30, -30, -30, 1));
        assertTrue(DepthDescentPolicy.shouldForceMinedStairsAfterCave(-33, -33, -32, 0));
        assertFalse(DepthDescentPolicy.shouldForceMinedStairsAfterCave(-10, -12, -15, 2));
    }
}