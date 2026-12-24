package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShelterBuildTest {

    @Test
    void hollowShelterHasDoorGapAndRoofLayer() {
        List<Pos> cells = ShelterBuild.cells(0, 64, 0, 3, 3);
        Set<Pos> set = new HashSet<>(cells);
        assertFalse(set.contains(new Pos(0, 64, 3)));
        assertFalse(set.contains(new Pos(0, 65, 3)));
        assertTrue(set.contains(new Pos(0, 66, 0)));
        assertEquals(49, set.stream().filter(p -> p.y() == 66).count());
    }

    @Test
    void doorGapIsOneWideAndTwoTallForPlayerHeight() {
        int radius = 2;
        int floorY = 64;
        List<Pos> gap = ShelterBuild.doorGapCells(0, floorY, 0, radius);
        assertEquals(2, gap.size());
        assertEquals(new Pos(0, floorY, radius), gap.get(0));
        assertEquals(new Pos(0, floorY + 1, radius), gap.get(1));
        List<Pos> shell = ShelterBuild.cells(0, floorY, 0, radius, 3);
        for (Pos door : gap) {
            assertFalse(new HashSet<>(shell).contains(door));
        }
    }

    @Test
    void starterShelterMatchesHarnessInteriorAndShellCounts() {
        int radius = 2;
        int height = 3;
        int floorY = 64;
        List<Pos> shell = ShelterBuild.cells(0, floorY, 0, radius, height);
        List<Pos> interior = ShelterBuild.interiorCells(0, floorY, 0, radius, height);
        assertEquals((radius * 2 - 1) * (radius * 2 - 1) * (height - 1), interior.size());
        assertEquals(18, interior.size());
        Set<Pos> shellSet = new HashSet<>(shell);
        for (Pos inside : interior) {
            assertFalse(shellSet.contains(inside), "interior cell must not be shell " + inside);
        }
        int perimeter = (radius * 2 + 1) * 4 - 4;
        int doorBlocks = 2;
        int expectedWalls = perimeter * (height - 1) - doorBlocks;
        long wallLayers = shell.stream().filter(p -> p.y() < floorY + height - 1).count();
        assertEquals(expectedWalls, wallLayers);
        assertEquals((radius * 2 + 1) * (radius * 2 + 1),
            shell.stream().filter(p -> p.y() == floorY + height - 1).count());
        assertFalse(shellSet.contains(new Pos(0, floorY, radius)));
        assertFalse(shellSet.contains(new Pos(0, floorY + 1, radius)));
    }

    @Test
    void wallRingsArePrefixConnectedFromNorthwestCorner() {
        int radius = 2;
        int floorY = 64;
        for (int y = floorY; y < floorY + 3; y++) {
            List<Pos> ring = ShelterBuild.wallRingAtY(0, floorY, 0, radius, y);
            assertFalse(ring.isEmpty());
            assertEquals(new Pos(-radius, y, -radius), ring.getFirst());
            assertTrue(ShelterBuild.wallRingPrefixConnected(ring),
                "ring not prefix-connected at y=" + y + " size=" + ring.size());
        }
    }
}