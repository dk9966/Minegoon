package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GatherRouteReserveTest {

    @Test
    void reservesCobblestoneNotCraftingTable() {
        assertTrue(GatherRouteReserve.reservesMaterialName("COBBLESTONE"));
        assertFalse(GatherRouteReserve.reservesMaterialName("CRAFTING_TABLE"));
    }

    @Test
    void withCobbleReservedAddsCobble() {
        var base = GatherRouteReserve.withCobbleReserved(java.util.Set.of());
        assertTrue(base.contains(org.bukkit.Material.COBBLESTONE));
    }
}