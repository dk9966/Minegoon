package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class HomecomingFollowTest {

    @Test
    void horizonCapsStepTowardMovingTarget() {
        Pos from = new Pos(0, 64, 0);
        Pos target = new Pos(20, 64, 0);
        Pos leg = Homecoming.horizon(from, target, 5.5);
        double dist = Math.sqrt(leg.distanceSquared(from));
        assertTrue(dist <= 6.5);
        assertNotEquals(target, leg);
    }

    @Test
    void horizonReturnsTargetWhenAlreadyClose() {
        Pos from = new Pos(1, 64, 2);
        Pos target = new Pos(2, 64, 3);
        assertEquals(target, Homecoming.horizon(from, target, 5.5));
    }

    private static void assertTrue(boolean condition) {
        if (!condition) {
            throw new AssertionError("expected true");
        }
    }
}