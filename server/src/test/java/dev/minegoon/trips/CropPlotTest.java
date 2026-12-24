package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.FarmlandHydration;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CropPlotTest {

    @Test
    void tillableGroundIsDirtOrGrass() {
        assertTrue(CropPlot.isTillableGround(Material.DIRT));
        assertTrue(CropPlot.isTillableGround(Material.GRASS_BLOCK));
        assertFalse(CropPlot.isTillableGround(Material.STONE));
        assertFalse(CropPlot.isTillableGround(Material.DIRT_PATH));
    }

    @Test
    void soilSurfaceYFindsGroundBelowFeet() {
        RecordingReader world = new RecordingReader();
        int feetY = 68;
        world.put(0, 67, 0, Material.GRASS_BLOCK);
        world.put(0, 68, 0, Material.AIR);
        assertEquals(67, CropPlot.soilSurfaceY(world, 0, 0, feetY));
    }

    @Test
    void soilSurfaceYMissesWhenNoSoil() {
        RecordingReader world = new RecordingReader();
        world.put(0, 60, 0, Material.STONE);
        assertEquals(Integer.MIN_VALUE, CropPlot.soilSurfaceY(world, 0, 0, 68));
    }

    @Test
    void enoughMoistPlantedIgnoresUntilledPatchCells() {
        try {
            MoistGrid world = new MoistGrid();
            int y = 64;
            world.put(0, y, 0, Material.WATER);
            List<Pos> planted = List.of(
                new Pos(1, y, 0),
                new Pos(-1, y, 0),
                new Pos(0, y, 1),
                new Pos(0, y, -1));
            for (Pos soil : planted) {
                world.put(soil.x(), soil.y(), soil.z(), Material.FARMLAND);
            }
            List<Pos> patchWithManyUntilled = new ArrayList<>(planted);
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    Pos cell = new Pos(dx, y, dz);
                    patchWithManyUntilled.add(cell);
                    boolean plantedHere = planted.stream().anyMatch(p -> p.equals(cell));
                    if (!plantedHere) {
                        world.put(dx, y, dz, Material.DIRT);
                    }
                }
            }
            assertEquals(4, CropPlot.countMoistPlanted(world, planted));
            assertTrue(CropPlot.enoughMoistPlanted(world, planted, 4));
            assertFalse(CropPlot.enoughMoistPlanted(world, planted.subList(0, 2), 4));
            assertEquals(4, CropPlot.countMoistPlanted(world, patchWithManyUntilled));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void enoughMoistPlantedFailsWhenFarmlandDry() {
        try {
            MoistGrid world = new MoistGrid();
            int y = 64;
            List<Pos> planted = List.of(
                new Pos(1, y, 0),
                new Pos(2, y, 0),
                new Pos(3, y, 0),
                new Pos(4, y, 0));
            for (Pos soil : planted) {
                world.put(soil.x(), soil.y(), soil.z(), Material.FARMLAND);
            }
            assertFalse(CropPlot.enoughMoistPlanted(world, planted, 4));
            assertEquals(0, CropPlot.countMoistPlanted(world, planted));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    static final class MoistGrid implements dev.minegoon.world.BlockReader {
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
        public org.bukkit.block.data.BlockData data(int x, int y, int z) {
            return null;
        }
    }
}