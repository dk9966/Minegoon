package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class HuntRoamReachTest {

    @Test
    void capsHorizontalRoamAtSixtyFourBlocks() {
        assertTrue(HuntRoamLandPolicy.withinAnimalRoamReach(new Pos(0, 64, 0), new Pos(48, 64, 0)));
        assertFalse(HuntRoamLandPolicy.withinAnimalRoamReach(new Pos(0, 64, 0), new Pos(-300, 64, -200)));
    }

    @Test
    void capsVerticalRoamAtTwentyFourBlocks() {
        assertFalse(HuntRoamLandPolicy.withinAnimalRoamReach(new Pos(0, 64, 0), new Pos(10, 100, 10)));
    }

    @Test
    void boundedEmptyHuntRoamsBeforeGivingUp() {
        assertEquals(6, HuntRoamLandPolicy.MAX_EMPTY_HUNT_ROAM_MOVES);
    }
}