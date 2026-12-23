package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BuildingBlocksTest {

    @Test
    void excludesNonBuildingMaterialNames() {
        assertFalse(BuildingBlocks.isPathPlaceableName("OAK_SAPLING"));
        assertFalse(BuildingBlocks.isPathPlaceableName("WHEAT_SEEDS"));
        assertFalse(BuildingBlocks.isPathPlaceableName("BREAD"));
        assertFalse(BuildingBlocks.isPathPlaceableName("TORCH"));
        assertFalse(BuildingBlocks.isPathPlaceableName("OAK_SLAB"));
        assertFalse(BuildingBlocks.isPathPlaceableName("SAND"));
        assertTrue(BuildingBlocks.isPathPlaceableName("COBBLESTONE"));
        assertTrue(BuildingBlocks.isPathPlaceableName("OAK_PLANKS"));
        assertTrue(BuildingBlocks.isPathPlaceableName("DIRT"));
    }
}