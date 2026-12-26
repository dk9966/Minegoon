package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void stallDetectedWhenMarkerMovesAwayButBotStandsStill() {
        assertTrue(Homecoming.followStallDetected(0.5, 6_000, 12, 8));
        assertFalse(Homecoming.followStallDetected(3, 6_000, 12, 8));
        assertFalse(Homecoming.followStallDetected(0.5, 2_000, 12, 8));
        assertFalse(Homecoming.followStallDetected(0.5, 6_000, 6, 8));
    }

    @Test
    void horizonReturnsTargetWhenAlreadyClose() {
        Pos from = new Pos(1, 64, 2);
        Pos target = new Pos(2, 64, 3);
        assertEquals(target, Homecoming.horizon(from, target, 5.5));
    }

}