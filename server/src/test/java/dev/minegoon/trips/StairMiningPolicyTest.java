package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StairMiningPolicyTest {

    @Test
    void descendStepMatchesPathClears() {
        assertEquals(StairMiningPolicy.BLOCKS_PER_DESCEND_STEP, StairMiningPolicy.descendStepClearCount());
    }
}