package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShelterInteriorReachTest {

    @Test
    void starterShellCellsReachableFromInteriorStands() {
        int radius = 2;
        int height = 3;
        int floorY = 64;
        List<Pos> shell = ShelterBuild.cells(0, floorY, 0, radius, height);
        assertEquals(55, shell.size());
        for (Pos cell : shell) {
            assertTrue(Builder.shellReachableFromInterior(cell, 0, floorY, 0, radius, 4.2),
                "no interior stand within reach of " + cell);
        }
    }

    @Test
    void footSearchHonorsHarnessShiftRadius() {
        Pos feet = new Pos(10, 64, 10);
        assertTrue(Builder.footWithinSearchRadius(feet, 13, 12, 3));
        assertTrue(Builder.footWithinSearchRadius(feet, 7, 8, 3));
        assertFalse(Builder.footWithinSearchRadius(feet, 14, 10, 3));
    }
}