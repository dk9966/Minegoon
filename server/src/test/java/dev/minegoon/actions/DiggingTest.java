package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class DiggingTest {

    @Test
    void shallowSurfaceTillableWithWaterIsNotMiningHazard() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 66, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(1, 66, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertTrue(Digging.shallowSurfaceTillableWithWater(world, 0, 66, 0));
        assertFalse(Digging.miningHazard(world, 0, 66, 0, false));
    }

    @Test
    void lavaBesideTillableIsStillHazard() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 66, 0), Material.DIRT);
        cells.put(new Pos(0, 67, 0), Material.LAVA);
        BlockReader world = reader(cells);
        assertTrue(Digging.miningHazard(world, 0, 66, 0, false));
    }

    private static BlockReader reader(Map<Pos, Material> cells) {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                return cells.getOrDefault(new Pos(x, y, z), Material.STONE);
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return type(x, y, z).createBlockData();
            }
        };
    }
}