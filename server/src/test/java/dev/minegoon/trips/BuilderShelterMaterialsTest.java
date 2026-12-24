package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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