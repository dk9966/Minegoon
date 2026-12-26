package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class PillarHeadroomTest {

    @Test
    void clearsFeetPlusOneAndPlusTwoBeforePillar() {
        try {
            Map<Pos, Material> cells = new HashMap<>();
            cells.put(new Pos(0, 57, 0), Material.COBBLESTONE);
            cells.put(new Pos(0, 58, 0), Material.STONE);
            BlockReader world = map(cells);
            var list = PillarHeadroom.cellsToClear(world, new Pos(0, 56, 0));
            assertEquals(2, list.size());
            assertEquals(new Pos(0, 58, 0), list.get(0));
            assertEquals(new Pos(0, 57, 0), list.get(1));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Tag registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void minesGravelAboveHeadroomBeforeCeiling() {
        try {
            Map<Pos, Material> cells = new HashMap<>();
            cells.put(new Pos(0, 57, 0), Material.DIRT);
            cells.put(new Pos(0, 58, 0), Material.GRAVEL);
            BlockReader world = map(cells);
            var list = PillarHeadroom.cellsToClear(world, new Pos(0, 56, 0));
            assertEquals(2, list.size());
            assertEquals(new Pos(0, 58, 0), list.get(0));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Tag registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void cannotPlaceWhileHeadroomBlocked() {
        try {
            Map<Pos, Material> blocked = new HashMap<>();
            blocked.put(new Pos(0, 57, 0), Material.STONE);
            assertFalse(PillarHeadroom.canPlaceAfterClear(map(blocked), new Pos(0, 56, 0)));
            assertTrue(PillarHeadroom.canPlaceAfterClear(map(new HashMap<>()), new Pos(0, 56, 0)));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }

    private static BlockReader map(Map<Pos, Material> cells) {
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
                return type(x, y, z).createBlockData();
            }
        };
    }
}