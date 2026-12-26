package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void rejectsCarvedStoneYardAndJungleCanopyWithoutPlacedBridge() {
        MapGrid world = carvedGapCourseNoise();
        int ay = 68;
        assertEquals(0, BridgeEvidence.maxDeckSpansOverAir(world, 0, ay, 0));
        assertFalse(BridgeEvidence.spansOpenAirNear(world, 0, ay, 0));
    }

    @Test
    void findsCobbleDeckWhenAnchorFeetAboveCarvedFloor() {
        MapGrid world = carvedGapCourseNoise();
        int anchorFeetY = 70;
        int floorY = 67;
        world.put(-29, floorY, -48, Material.COBBLESTONE);
        world.put(-29, floorY - 1, -48, Material.AIR);
        world.put(-28, floorY, -48, Material.COBBLESTONE);
        world.put(-28, floorY - 1, -48, Material.AIR);
        assertTrue(BridgeEvidence.spansOpenAirNear(world, -32, anchorFeetY, -48));
    }

    @Test
    void acceptsCobblestoneBridgeAcrossTwoBlockTrench() {
        MapGrid world = carvedGapCourseNoise();
        int ay = 68;
        int floorY = ay - 1;
        world.put(1, floorY, 0, Material.COBBLESTONE);
        world.put(1, floorY - 1, 0, Material.AIR);
        world.put(2, floorY, 0, Material.COBBLESTONE);
        world.put(2, floorY - 1, 0, Material.AIR);
        assertTrue(BridgeEvidence.spansOpenAirNear(world, 0, ay, 0));
        assertEquals(2, BridgeEvidence.maxDeckSpansOverAir(world, 0, ay, 0));
    }

    @Test
    void acceptsPlanksBridgeAcrossTwoBlockTrench() {
        MapGrid world = carvedGapCourseNoise();
        int ay = 68;
        int floorY = ay - 1;
        world.put(0, floorY, 1, Material.OAK_PLANKS);
        world.put(0, floorY - 1, 1, Material.AIR);
        world.put(0, floorY, 2, Material.OAK_PLANKS);
        world.put(0, floorY - 1, 2, Material.AIR);
        assertTrue(BridgeEvidence.spansOpenAirNear(world, 0, ay, 0));
    }

    /** Floating STONE deck and jungle leaves/logs over air — must not count as a bridge. */
    private static MapGrid carvedGapCourseNoise() {
        MapGrid world = new MapGrid();
        int floorY = 67;
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                if ((x + z) % 2 == 0) {
                    world.put(x, floorY, z, Material.STONE);
                    world.put(x, floorY - 1, z, Material.AIR);
                }
                if ((x * z) % 5 == 0) {
                    world.put(x, floorY + 2, z, Material.OAK_LEAVES);
                    world.put(x, floorY + 1, z, Material.AIR);
                }
                if ((x - z) % 4 == 0) {
                    world.put(x, floorY, z + 1, Material.OAK_LOG);
                    world.put(x, floorY - 1, z + 1, Material.AIR);
                }
            }
        }
        return world;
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