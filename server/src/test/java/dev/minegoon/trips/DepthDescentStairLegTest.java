package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DepthDescentStairLegTest {

    @Test
    void stairLegUsesTwentyFourBlocksWhenTwentyEightAboveTarget() {
        assertEquals(24, DepthDescentPolicy.stairSteps(-28, -54));
    }

    @Test
    void stairLegPolicyConstantIsTwentyFour() {
        assertEquals(24, DepthDescentPolicy.STAIR_LEG);
    }

    @Test
    void stairLegFinishesShortRemainderExactly() {
        assertEquals(4, DepthDescentPolicy.stairSteps(-50, -54));
    }
}