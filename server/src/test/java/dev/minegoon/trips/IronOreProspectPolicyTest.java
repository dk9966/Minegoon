package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class IronOreProspectPolicyTest {

    @Test
    void shallowBandRejectsHorizontalCaveAtSameHeight() {
        Pos feet = new Pos(0, 63, 0);
        assertFalse(IronOreProspectPolicy.allowCaveTarget(feet, new Pos(-30, 63, -69)));
    }

    @Test
    void shallowBandAcceptsCaveDescendingTowardIronPeak() {
        Pos feet = new Pos(0, 63, 0);
        assertTrue(IronOreProspectPolicy.allowCaveTarget(feet, new Pos(-30, 25, -69)));
    }

    @Test
    void shallowBandAcceptsFloorAlreadyInPeakBand() {
        Pos feet = new Pos(0, 63, 0);
        assertTrue(IronOreProspectPolicy.allowCaveTarget(feet, new Pos(0, 28, 0)));
    }

    @Test
    void highBandFeetTriggerDescendPolicy() {
        assertTrue(IronOreProspectPolicy.highBandDescendFeet(62));
        assertFalse(IronOreProspectPolicy.highBandDescendFeet(30));
    }

    @Test
    void highFeetRejectCaveAboveFortyEvenWhenShallowBandWouldAllow() {
        Pos feet = new Pos(0, 68, 0);
        assertFalse(IronOreProspectPolicy.allowCaveTarget(feet, new Pos(-15, 63, -61)));
        assertTrue(IronOreProspectPolicy.allowCaveTarget(feet, new Pos(-15, 38, -61)));
    }

    @Test
    void highBandStairLegTargetsPeakBandFromSurface() {
        assertEquals(28, IronOreProspectPolicy.highBandStairFloor(63));
        assertEquals(24, IronOreProspectPolicy.highBandStairSteps(63));
        assertEquals(0, IronOreProspectPolicy.highBandStairSteps(28));
    }
}