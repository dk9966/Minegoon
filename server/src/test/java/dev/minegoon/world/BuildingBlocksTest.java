package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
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

    @Test
    void rejectsNonBlockInventoryTypes() {
        assertFalse(BuildingBlocks.isPathPlaceable(Material.BREAD));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.STONE_SWORD));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.WOODEN_PICKAXE));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.STONE_AXE));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.WHEAT_SEEDS));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.BUCKET));
        assertFalse(BuildingBlocks.isPathPlaceable(Material.OAK_SAPLING));
    }

    @Test
    void countsPlaceableBlocksOnly() {
        int total = 0;
        Material[] contents = {
            Material.BREAD, Material.STONE_SWORD, Material.COBBLESTONE, Material.OAK_PLANKS, Material.COBBLESTONE
        };
        for (Material stack : contents) {
            if (BuildingBlocks.isPathPlaceable(stack)) {
                total++;
            }
        }
        assertEquals(3, total);
    }
}