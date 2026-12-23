package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class BuilderChasmTest {

    @Test
    void shallowDipIsNotAChasm() {
        RecordingReader world = new RecordingReader();
        int y = 65;
        world.put(0, y, 0, Material.AIR);
        world.put(0, y - 1, 0, Material.AIR);
        world.put(0, y - 2, 0, Material.GRASS_BLOCK);
        assertFalse(Builder.deepChasmBelow(world, 0, y, 0));
    }

    @Test
    void twoAirCellsBelowDeckIsAChasm() {
        RecordingReader world = new RecordingReader();
        int y = 65;
        world.put(0, y, 0, Material.AIR);
        world.put(0, y - 1, 0, Material.AIR);
        world.put(0, y - 2, 0, Material.AIR);
        world.put(0, y - 3, 0, Material.STONE);
        assertTrue(Builder.deepChasmBelow(world, 0, y, 0));
    }
}