package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthDescentPolicyTest {

    @Test
    void stairLegNeverExceedsMax() {
        assertEquals(10, DepthDescentPolicy.stairSteps(4, -54));
        assertEquals(10, DepthDescentPolicy.stairSteps(40, -54));
        assertEquals(12, DepthDescentPolicy.stairSteps(70, 58));
    }

    @Test
    void stairLegZeroWhenAlreadyDeepEnough() {
        assertEquals(0, DepthDescentPolicy.stairSteps(-55, -54));
    }

    @Test
    void cavesAttemptBeforeStairsIsBounded() {
        assertTrue(DepthDescentPolicy.CAVE_ATTEMPTS_BEFORE_STAIRS >= 3);
    }
}