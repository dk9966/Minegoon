package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class DiamondDepthProspectPolicyTest {

    @Test
    void inBandCoversMiningStrip() {
        assertTrue(DiamondDepthProspectPolicy.inBand(-55));
        assertTrue(DiamondDepthProspectPolicy.inBand(-59));
        assertFalse(DiamondDepthProspectPolicy.inBand(-44));
    }

    @Test
    void blocksFortyBlockCaveLeap() {
        Pos feet = new Pos(-58, 11, 35);
        Pos floor = new Pos(-59, -29, 35);
        assertTrue(DiamondDepthProspectPolicy.preferDescendOverCave(feet, floor));
    }
}