package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DepthDescentStairLegTest {

    @Test
    void stairLegUsesTenBlocksWhenTwentyEightAboveTarget() {
        assertEquals(10, DepthDescentPolicy.stairSteps(-28, -54));
    }

    @Test
    void stairLegFinishesShortRemainderExactly() {
        assertEquals(4, DepthDescentPolicy.stairSteps(-50, -54));
    }
}