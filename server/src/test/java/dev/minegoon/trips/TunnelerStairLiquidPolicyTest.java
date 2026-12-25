package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class TunnelerStairLiquidPolicyTest {

    @Test
    void stairDescendSkipsWaterInFeetOrHeadCell() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(1, 53, 0), Material.WATER);
        cells.put(new Pos(1, 54, 0), Material.AIR);
        BlockReader wet = reader(cells);
        assertTrue(TunnelerStairLiquidPolicy.blocksStairDescend(wet, new Pos(1, 53, 0)));

        cells.clear();
        cells.put(new Pos(2, 54, 0), Material.STONE);
        cells.put(new Pos(2, 55, 0), Material.WATER);
        assertTrue(TunnelerStairLiquidPolicy.blocksStairDescend(reader(cells), new Pos(2, 54, 0)));

        cells.clear();
        cells.put(new Pos(3, 54, 0), Material.STONE);
        cells.put(new Pos(3, 55, 0), Material.AIR);
        assertFalse(TunnelerStairLiquidPolicy.blocksStairDescend(reader(cells), new Pos(3, 54, 0)));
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