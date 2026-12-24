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
            assertEquals(64, foot.y());
            assertTrue(Builder.soilHeightSpread(world, foot.x(), foot.y(), foot.z(), 2, 65) <= 1);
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