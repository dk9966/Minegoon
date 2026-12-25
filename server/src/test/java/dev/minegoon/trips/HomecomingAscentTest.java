package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HomecomingAscentTest {

    @Test
    void scoresTowardTargetHigherThanAway() {
        assertTrue(HomecomingAscent.scoreHeadingToward(5, 0, 1, 0) > HomecomingAscent.scoreHeadingToward(5, 0, -1, 0));
    }
}