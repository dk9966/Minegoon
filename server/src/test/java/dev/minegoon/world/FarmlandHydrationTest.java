package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class FarmlandHydrationTest {

    @Test
    void waterFourBlocksAwayHydratesFarmland() {
        Grid world = new Grid();
        world.put(0, 64, 0, Material.FARMLAND);
        world.put(4, 64, 0, Material.WATER);
        assertTrue(FarmlandHydration.waterInfluences(world, 0, 64, 0));
    }

    @Test
    void dryFarmlandWithoutNearbyWaterFails() {
        Grid world = new Grid();
        world.put(0, 64, 0, Material.FARMLAND);
        assertFalse(FarmlandHydration.moist(world, 0, 64, 0));
    }

    static final class Grid implements BlockReader {
        private final Map<String, Material> cells = new HashMap<>();

        void put(int x, int y, int z, Material type) {
            cells.put(x + "," + y + "," + z, type);
        }

        @Override
        public String world() {
            return "test";
        }

        @Override
        public Material type(int x, int y, int z) {
            return cells.getOrDefault(x + "," + y + "," + z, Material.AIR);
        }

        @Override
        public BlockData data(int x, int y, int z) {
            return null;
        }
    }
}