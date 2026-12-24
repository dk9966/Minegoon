package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class BridgeEvidenceTest {

    @Test
    void countsDeckRunAfterSolidApproachBank() {
        MapGrid world = new MapGrid();
        int ay = 67;
        int floorY = ay - 1;
        world.put(1, floorY, 0, Material.GRASS_BLOCK);
        world.put(1, floorY - 1, 0, Material.DIRT);
        world.put(2, floorY, 0, Material.STONE);
        world.put(2, floorY - 1, 0, Material.DIRT);
        world.put(3, floorY, 0, Material.COBBLESTONE);
        world.put(3, floorY - 1, 0, Material.AIR);
        world.put(4, floorY, 0, Material.COBBLESTONE);
        world.put(4, floorY - 1, 0, Material.AIR);
        assertTrue(BridgeEvidence.spansOpenAirNear(world, 0, ay, 0));
        assertEquals(2, BridgeEvidence.longestDeckRun(world, 0, floorY, 0, 1, 0));
    }

    static final class MapGrid implements BlockReader {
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