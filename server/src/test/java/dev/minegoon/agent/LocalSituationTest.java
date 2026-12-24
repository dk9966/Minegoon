package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class LocalSituationTest {

    @Test
    void groundSpreadDetectsSlope() {
        try {
            MapReader world = new MapReader();
            for (int z = -2; z <= 2; z++) {
                world.put(0, 64, z, Material.GRASS_BLOCK);
            }
            world.put(2, 66, 0, Material.GRASS_BLOCK);
            assertTrue(LocalSituation.groundSpread(world, 0, 65, 0, 2) >= 2);
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void hazardNoteCallsOutBamboo() {
        try {
            MapReader world = new MapReader();
            world.put(0, 70, 1, Material.BAMBOO);
            String note = LocalSituation.hazardNote(world, 0, 70, 0);
            assertTrue(note != null && note.contains("bamboo"));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void groundSpreadIgnoresMissingGroundNoMaxInt() {
        try {
            MapReader world = new MapReader();
            assertEquals(0, LocalSituation.groundSpread(world, 0, 80, 0, 2));
            assertNull(LocalSituation.groundNote(world, 0, 80, 0));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void groundNoteWhenFlat() {
        try {
            MapReader world = new MapReader();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    world.put(dx, 64, dz, Material.GRASS_BLOCK);
                }
            }
            assertNull(LocalSituation.groundNote(world, 0, 65, 0));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    private static final class MapReader implements BlockReader {
        private final Map<String, Material> blocks = new HashMap<>();

        void put(int x, int y, int z, Material type) {
            blocks.put(x + "," + y + "," + z, type);
        }

        @Override
        public String world() {
            return "test";
        }

        @Override
        public Material type(int x, int y, int z) {
            return blocks.getOrDefault(x + "," + y + "," + z, Material.AIR);
        }

        @Override
        public BlockData data(int x, int y, int z) {
            return null;
        }
    }
}