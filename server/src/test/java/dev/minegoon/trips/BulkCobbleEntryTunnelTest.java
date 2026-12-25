package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class BulkCobbleEntryTunnelTest {

    @Test
    void appliesToLargeCobbleOrders() {
        Set<Material> stone = EnumSet.of(Material.STONE, Material.COBBLESTONE);
        assertTrue(BulkCobbleEntryTunnel.applies(48, stone));
        assertFalse(BulkCobbleEntryTunnel.applies(8, stone));
    }

    @Test
    void forwardSliceMinesFeetAndHeadOnly() {
        assertEquals(2, BulkCobbleEntryTunnel.sliceMineHeights().length);
        assertEquals(0, BulkCobbleEntryTunnel.sliceMineHeights()[0]);
        assertEquals(1, BulkCobbleEntryTunnel.sliceMineHeights()[1]);
    }

    @Test
    void detectsStoneUnderGrass() {
        MapReader world = new MapReader();
        world.put(0, 64, 0, Material.AIR);
        world.put(0, 63, 0, Material.GRASS_BLOCK);
        world.put(0, 62, 0, Material.STONE);
        Set<Material> minable = EnumSet.of(Material.STONE, Material.COBBLESTONE);
        assertTrue(BulkCobbleEntryTunnel.stoneBesideOrUnder(world, new Pos(0, 64, 0), minable));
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