package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ShallowIronStairDryGroundPolicyTest {

    @Test
    void waterWithinThreeBlocksDetectsRiverShore() {
        Map<Pos, Material> cells = new HashMap<>();
        fillDryPad(cells, 0, 54, 0);
        cells.put(new Pos(3, 54, 0), Material.WATER);
        BlockReader shore = reader(cells);
        assertTrue(ShallowIronStairDryGroundPolicy.waterWithin(shore, new Pos(0, 55, 0),
            ShallowIronStairDryGroundPolicy.WATER_PROXIMITY_RADIUS));
    }

    @Test
    void distantPadClearsWaterByTwelveBlocksHorizontally() {
        Map<Pos, Material> cells = new HashMap<>();
        fillDryPad(cells, 20, 55, 0);
        cells.put(new Pos(0, 54, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertFalse(ShallowIronStairDryGroundPolicy.waterWithin(world, new Pos(20, 56, 0),
            ShallowIronStairDryGroundPolicy.WATER_PROXIMITY_RADIUS));
        assertTrue(ShallowIronStairDryGroundPolicy.horizontalWaterDistance(world, new Pos(20, 56, 0))
            >= ShallowIronStairDryGroundPolicy.MIN_WATER_CLEARANCE);
        assertTrue(ShallowIronStairDryGroundPolicy.mineableDryUnderfoot(world, new Pos(20, 56, 0)));
    }

    private static void fillDryPad(Map<Pos, Material> cells, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                cells.put(new Pos(x + dx, y, z + dz), Material.STONE);
                cells.put(new Pos(x + dx, y + 1, z + dz), Material.AIR);
            }
        }
    }

    private static BlockReader reader(Map<Pos, Material> cells) {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                return cells.getOrDefault(new Pos(x, y, z), Material.AIR);
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return null;
            }
        };
    }
}