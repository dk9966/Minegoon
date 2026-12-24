package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class WallOreApproachTest {

    @Test
    void withinTwentyFourBlocks() {
        Pos feet = new Pos(0, 10, 0);
        assertTrue(WallOreApproach.withinApproachRadius(feet, new Pos(20, 10, 0)));
        assertTrue(WallOreApproach.withinApproachRadius(feet, new Pos(0, 10, 24)));
        assertFalse(WallOreApproach.withinApproachRadius(feet, new Pos(25, 10, 0)));
    }

    @Test
    void tunnelUpWhenOreIsHigher() {
        Pos feet = new Pos(0, 10, 0);
        assertEquals(WallOreApproach.Tunnel.UP, WallOreApproach.tunnelKind(feet, new Pos(4, 14, 0)));
    }

    @Test
    void tunnelDownWhenOreIsLower() {
        Pos feet = new Pos(0, 10, 0);
        assertEquals(WallOreApproach.Tunnel.DOWN, WallOreApproach.tunnelKind(feet, new Pos(2, 6, 0)));
    }

    @Test
    void tunnelHorizontalWhenOreIsNearSameHeight() {
        Pos feet = new Pos(0, 10, 0);
        assertEquals(WallOreApproach.Tunnel.HORIZONTAL, WallOreApproach.tunnelKind(feet, new Pos(8, 11, 0)));
    }

    @Test
    void tunnelStepsScaleWithDistance() {
        Pos feet = new Pos(0, 0, 0);
        assertTrue(WallOreApproach.tunnelSteps(feet, new Pos(12, 0, 0)) >= 3);
        assertTrue(WallOreApproach.tunnelSteps(feet, new Pos(3, 0, 0)) >= 2);
    }
}