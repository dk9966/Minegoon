package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class DiggingBulkStoneTest {

    @Test
    void reachableExposedSkipsFloorUnderFeet() {
        BlockReader world = flatStoneFloor();
        Pos feet = new Pos(0, 64, 0);
        Set<Material> minable = EnumSet.of(Material.STONE);
        var blocks = Digging.reachableExposedGatherBlocks(world, feet, minable);
        assertFalse(blocks.stream().anyMatch(p -> p.x() == 0 && p.y() == 63 && p.z() == 0));
    }

    @Test
    void reachableExposedListsContiguousStoneInReach() {
        BlockReader world = stubWorld();
        Pos feet = new Pos(0, 64, 0);
        Set<Material> minable = EnumSet.of(Material.STONE);
        var blocks = Digging.reachableExposedGatherBlocks(world, feet, minable);
        assertEquals(2, blocks.size());
        assertTrue(blocks.stream().anyMatch(p -> p.x() == 1 && p.y() == 64 && p.z() == 0));
        assertTrue(blocks.stream().anyMatch(p -> p.x() == 2 && p.y() == 64 && p.z() == 0));
    }

    private static BlockReader flatStoneFloor() {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                if (y == 63 && Math.abs(x) <= 3 && Math.abs(z) <= 3) {
                    return Material.STONE;
                }
                return Material.AIR;
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return type(x, y, z).createBlockData();
            }
        };
    }

    private static BlockReader stubWorld() {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                if (y == 63 && x >= -2 && x <= 2 && z >= -2 && z <= 2) {
                    return Material.DIRT;
                }
                if (y == 64 && (x == 1 || x == 2) && z == 0) {
                    return Material.STONE;
                }
                return Material.AIR;
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return type(x, y, z).createBlockData();
            }
        };
    }
}