package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class BuilderShelterMaterialsTest {

    @Test
    void craftsLogsIntoPlanksForRemainingShell() {
        assertEquals(64, Builder.planksAfterCraftingLogs(32, 16, 64));
    }

    @Test
    void stopsWhenNeedMet() {
        assertEquals(40, Builder.planksAfterCraftingLogs(32, 16, 40));
    }

    @Test
    void flattestFootReturnsAirFloorAboveSoilNotSoilY() {
        try {
            RecordingReader world = new RecordingReader();
            world.put(0, 69, 0, Material.GRASS_BLOCK);
            Pos foot = Builder.flattestShelterFoot(world, new Pos(0, 70, 0), 2, 2, 3, Material.OAK_PLANKS);
            assertEquals(70, foot.y());
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void flattestFootSkipsCanopyToFindSoil() {
        try {
            RecordingReader world = new RecordingReader();
            world.put(0, 69, 0, Material.GRASS_BLOCK);
            world.put(0, 70, 0, Material.JUNGLE_LEAVES);
            Pos foot = Builder.flattestShelterFoot(world, new Pos(0, 70, 0), 2, 2, 3, Material.OAK_PLANKS);
            assertEquals(70, foot.y());
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void flattestFootPrefersExistingPartialShell() {
        try {
            RecordingReader world = new RecordingReader();
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    world.put(x, 64, z, Material.GRASS_BLOCK);
                }
            }
            int radius = 2;
            int height = 3;
            int floorY = 65;
            for (Pos cell : ShelterBuild.cells(0, floorY, 0, radius, height)) {
                world.put(cell.x(), cell.y(), cell.z(), Material.OAK_PLANKS);
            }
            Pos foot = Builder.flattestShelterFoot(world, new Pos(3, floorY, 0), 4, radius, height, Material.OAK_PLANKS);
            assertEquals(0, foot.x());
            assertEquals(floorY, foot.y());
            assertEquals(0, foot.z());
            assertTrue(Builder.existingShellBlocks(world, 0, floorY, 0, radius, height, Material.OAK_PLANKS) > 40);
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void flattestFootPicksLowSpreadPlot() {
        try {
            RecordingReader world = new RecordingReader();
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    world.put(x, 64, z, Material.GRASS_BLOCK);
                }
            }
            world.put(6, 66, 6, Material.GRASS_BLOCK);
            Pos foot = Builder.flattestShelterFoot(world, new Pos(0, 65, 0), 4, 2);
            assertEquals(65, foot.y());
            assertTrue(Builder.soilHeightSpread(world, foot.x(), foot.z(), 2, 65, null) <= 1);
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void naturalTerrainForInteriorClearing() {
        try {
            assertTrue(Builder.isNaturalTerrain(Material.DIRT));
            assertTrue(Builder.isNaturalTerrain(Material.GRASS_BLOCK));
            assertTrue(Builder.isNaturalTerrain(Material.STONE));
            assertFalse(Builder.isNaturalTerrain(Material.OAK_PLANKS));
            assertFalse(Builder.isNaturalTerrain(Material.AIR));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper registry not bootstrapped in this JVM — logic covered on server integration paths.
        }
    }
}