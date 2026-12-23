package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CropPlotTest {

    @Test
    void tillableGroundIsDirtOrGrass() {
        assertTrue(CropPlot.isTillableGround(Material.DIRT));
        assertTrue(CropPlot.isTillableGround(Material.GRASS_BLOCK));
        assertFalse(CropPlot.isTillableGround(Material.STONE));
        assertFalse(CropPlot.isTillableGround(Material.DIRT_PATH));
    }

    @Test
    void soilSurfaceYFindsGroundBelowFeet() {
        RecordingReader world = new RecordingReader();
        int feetY = 68;
        world.put(0, 67, 0, Material.GRASS_BLOCK);
        world.put(0, 68, 0, Material.AIR);
        assertEquals(67, CropPlot.soilSurfaceY(world, 0, 0, feetY));
    }

    @Test
    void soilSurfaceYMissesWhenNoSoil() {
        RecordingReader world = new RecordingReader();
        world.put(0, 60, 0, Material.STONE);
        assertEquals(Integer.MIN_VALUE, CropPlot.soilSurfaceY(world, 0, 0, 68));
    }
}