package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void waterBasinNeedsSolidWalls() {
        MoistGrid world = new MoistGrid();
        int y = 64;
        world.put(0, y, 0, Material.DIRT);
        world.put(1, y, 0, Material.DIRT);
        world.put(-1, y, 0, Material.DIRT);
        world.put(0, y, 1, Material.DIRT);
        world.put(0, y, -1, Material.DIRT);
        world.put(0, y - 1, 0, Material.DIRT);
        assertTrue(CropPlot.waterBasinWalled(world, 0, y, 0));
        world.put(1, y, 0, Material.AIR);
        assertFalse(CropPlot.waterBasinWalled(world, 0, y, 0));
    }

    @Test
    void soilHydratesOnlySameYOrOneBelowWater() {
        int waterY = 66;
        assertTrue(CropPlot.soilHydratesFromWater(waterY, waterY));
        assertTrue(CropPlot.soilHydratesFromWater(waterY - 1, waterY));
        assertFalse(CropPlot.soilHydratesFromWater(waterY + 1, waterY));
    }

    @Test
    void clusterNeverSelectsSoilAboveWater() {
        MoistGrid world = new MoistGrid();
        int waterY = 67;
        world.put(0, waterY, 0, Material.WATER);
        world.put(1, waterY, 0, Material.DIRT);
        world.put(-1, waterY, 0, Material.DIRT);
        world.put(0, waterY, 1, Material.DIRT);
        world.put(0, waterY, -1, Material.DIRT);
        world.put(0, waterY - 1, 0, Material.DIRT);
        world.put(1, waterY - 1, 0, Material.DIRT);
        world.put(-1, waterY - 1, 0, Material.DIRT);
        world.put(0, waterY - 1, 1, Material.DIRT);
        world.put(-1, waterY, 1, Material.DIRT);
        world.put(1, waterY, -1, Material.DIRT);
        CropPlot.PlotPatch patch = CropPlot.clusterAroundWater(world, 0, waterY, 0, 4, 70);
        assertNotNull(patch);
        assertFalse(patch.tillable().stream().anyMatch(p -> p.y() > waterY));
        assertTrue(patch.tillable().stream().allMatch(p -> CropPlot.soilHydratesFromWater(p.y(), waterY)));
        assertTrue(patch.tillable().stream()
            .allMatch(p -> FarmlandHydration.waterInfluences(world, p.x(), p.y(), p.z())));
    }

    @Test
    void clusterOnSlopedHillsideFindsHydratedCells() {
        MoistGrid world = new MoistGrid();
        int waterY = 67;
        world.put(0, waterY, 0, Material.DIRT);
        world.put(1, waterY, 0, Material.DIRT);
        world.put(-1, waterY, 0, Material.DIRT);
        world.put(0, waterY, 1, Material.DIRT);
        world.put(0, waterY, -1, Material.DIRT);
        world.put(0, waterY - 1, 0, Material.DIRT);
        world.put(1, waterY - 1, 0, Material.DIRT);
        world.put(0, waterY - 1, 1, Material.DIRT);
        world.put(2, waterY - 1, 2, Material.DIRT);
        CropPlot.PlotPatch patch = CropPlot.clusterAroundWater(world, 0, waterY, 0, 4, 70);
        assertNotNull(patch);
        assertTrue(patch.tillable().size() >= 4);
        assertTrue(patch.tillable().stream().allMatch(p -> CropPlot.soilHydratesFromWater(p.y(), waterY)));
    }

    @Test
    void enoughMoistPlantedIgnoresUntilledPatchCells() {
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
        assertTrue(FarmlandHydration.moist(world, 1, y, 0));
        assertEquals(4, CropPlot.countMoistPlanted(world, planted));
        assertTrue(CropPlot.enoughMoistPlanted(world, planted, 4));
        assertFalse(CropPlot.enoughMoistPlanted(world, planted.subList(0, 2), 4));
        assertEquals(4, CropPlot.countMoistPlanted(world, patchWithManyUntilled));
    }

    @Test
    void hydrationSatisfiedCountsInfluenceBeyondMoistCounter() {
        MoistGrid world = new MoistGrid();
        int y = 64;
        List<Pos> dryPlot = List.of(new Pos(5, y, 0), new Pos(6, y, 0));
        for (Pos soil : dryPlot) {
            world.put(soil.x(), soil.y(), soil.z(), Material.FARMLAND);
        }
        assertEquals(0, CropPlot.countMoistPlanted(world, dryPlot));
        assertFalse(CropPlot.hydrationSatisfied(world, dryPlot, 2));
        world.put(0, y, 0, Material.WATER);
        List<Pos> nearWater = List.of(new Pos(1, y, 0), new Pos(-1, y, 0), new Pos(0, y, 1), new Pos(0, y, -1));
        for (Pos soil : nearWater) {
            world.put(soil.x(), soil.y(), soil.z(), Material.FARMLAND);
        }
        assertTrue(CropPlot.hydrationSatisfied(world, nearWater, 4));
        assertEquals(4, CropPlot.countHydratedPlanted(world, nearWater));
    }

    @Test
    void waterSourceNearFindsStillWaterWithinRadius() {
        MoistGrid world = new MoistGrid();
        world.put(5, 64, 0, Material.WATER);
        Pos center = new Pos(0, 64, 0);
        Pos found = CropPlot.waterSourceNear(world, center, 6);
        assertNotNull(found);
        assertEquals(new Pos(5, 64, 0), found);
        assertNull(CropPlot.waterSourceNear(world, center, 4));
    }

    @Test
    void enoughMoistPlantedFailsWhenFarmlandDry() {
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
    }

    static final class MoistGrid implements dev.minegoon.world.BlockReader {
        private final Map<String, Material> cells = new HashMap<>();
        private final Map<String, org.bukkit.block.data.BlockData> data = new HashMap<>();

        void put(int x, int y, int z, Material type) {
            cells.put(x + "," + y + "," + z, type);
        }

        void putData(int x, int y, int z, org.bukkit.block.data.BlockData blockData) {
            put(x, y, z, blockData.getMaterial());
            data.put(x + "," + y + "," + z, blockData);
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
            return data.get(x + "," + y + "," + z);
        }
    }
}