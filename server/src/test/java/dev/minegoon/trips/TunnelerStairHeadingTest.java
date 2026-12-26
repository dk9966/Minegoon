package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TunnelerStairHeadingTest {

    @Test
    void stairHeadingCyclesThroughFourCardinals() {
        int heading = 0;
        for (int i = 0; i < 4; i++) {
            heading = Tunneler.nextStairHeading(heading);
        }
        assertEquals(0, heading);
        assertEquals(0, Tunneler.nextStairHeading(3));
    }
}