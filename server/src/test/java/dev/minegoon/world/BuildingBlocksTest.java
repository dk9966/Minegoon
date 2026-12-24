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
        assertFalse(BuildingBlocks.isPathPlaceableName("CRAFTING_TABLE"));
        assertFalse(BuildingBlocks.isPathPlaceableName("FURNACE"));
    }

    @Test
    void rejectsItemsAndLooseMaterials() {
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "STICK"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "ROTTEN_FLESH"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "COOKED_BEEF"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "COAL"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "DIAMOND"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "ENDER_PEARL"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "WHEAT_SEEDS"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "BREAD"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "STONE_SWORD"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "BUCKET"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(false, false, false, "OAK_SAPLING"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(true, true, true, "SAND"));
        assertFalse(BuildingBlocks.isPathPlaceableTraits(true, true, true, "GRAVEL"));
    }

    @Test
    void acceptsSolidBuildingBlocks() {
        assertTrue(BuildingBlocks.isPathPlaceableTraits(true, true, true, "COBBLESTONE"));
        assertTrue(BuildingBlocks.isPathPlaceableTraits(true, true, true, "DIRT"));
        assertTrue(BuildingBlocks.isPathPlaceableTraits(true, true, true, "OAK_PLANKS"));
        assertTrue(BuildingBlocks.isPathPlaceableTraits(true, true, true, "NETHERRACK"));
        assertTrue(BuildingBlocks.isPathPlaceableTraits(true, true, true, "STONE"));
    }

    @Test
    void cobblestoneReservedForPlanCraftNotCraftingTable() {
        assertTrue(BuildingBlocks.isPathPlaceableName("COBBLESTONE"));
        assertFalse(BuildingBlocks.isPathPlaceableName("CRAFTING_TABLE"));
    }

    @Test
    void gatheredCobbleDoesNotCountForRoutes() {
        assertFalse(BuildingBlocks.countsForRoutesName("COBBLESTONE", java.util.Set.of("COBBLESTONE")));
        assertTrue(BuildingBlocks.countsForRoutesName("COBBLESTONE", java.util.Set.of()));
        assertFalse(BuildingBlocks.countsForRoutesName("CRAFTING_TABLE", java.util.Set.of()));
    }

    @Test
    void countsPlaceableBlocksOnly() {
        int total = 0;
        for (String name : new String[] {"BREAD", "STONE_SWORD", "COBBLESTONE", "OAK_PLANKS"}) {
            boolean block = name.equals("COBBLESTONE") || name.equals("OAK_PLANKS");
            if (BuildingBlocks.isPathPlaceableTraits(block, block, block, name)) {
                total++;
            }
        }
        assertEquals(2, total);
    }

    @Test
    void materialApiMatchesTraitsWhenRegistryIsUp() {
        try {
            assertFalse(BuildingBlocks.isPathPlaceable(Material.STICK));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.ROTTEN_FLESH));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.COOKED_BEEF));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.COAL));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.DIAMOND));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.ENDER_PEARL));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.WHEAT_SEEDS));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.BREAD));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.STONE_SWORD));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.BUCKET));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.OAK_SAPLING));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.SAND));
            assertFalse(BuildingBlocks.isPathPlaceable(Material.GRAVEL));
            assertTrue(BuildingBlocks.isPathPlaceable(Material.COBBLESTONE));
            assertTrue(BuildingBlocks.isPathPlaceable(Material.DIRT));
            assertTrue(BuildingBlocks.isPathPlaceable(Material.OAK_PLANKS));
            assertTrue(BuildingBlocks.isPathPlaceable(Material.NETHERRACK));
            assertTrue(BuildingBlocks.isPathPlaceable(Material.STONE));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError ignored) {
            // Plain JVM unit tests have no registry; trait tests above cover the rules.
        }
    }
}