package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class GatherReachTest {

    @Test
    void adjacentExposedStoneIsAlreadyMinable() {
        MapReader world = new MapReader();
        for (int dx = -2; dx <= 0; dx++) {
            for (int dy = 60; dy <= 63; dy++) {
                for (int dz = -2; dz <= 0; dz++) {
                    world.put(-88 + dx, dy, -73 + dz, Material.AIR);
                }
            }
        }
        world.put(-87, 61, -73, Material.STONE);
        world.put(-88, 59, -73, Material.GRASS_BLOCK);
        Pos feet = new Pos(-88, 60, -73);
        Pos stone = new Pos(-87, 61, -73);
        assertTrue(GatherReach.canMineFromFeet(world, feet, stone));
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