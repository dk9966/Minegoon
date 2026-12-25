package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ChainedSurfaceCobblePolicyTest {

    @Test
    void chainsSurfaceMiningFromSixCobble() {
        assertTrue(ChainedSurfaceCobblePolicy.applies(6, Set.of(Material.STONE)));
        assertTrue(ChainedSurfaceCobblePolicy.applies(11, Set.of(Material.COBBLESTONE)));
    }

    @Test
    void smallBootstrapGathersStayScattered() {
        assertFalse(ChainedSurfaceCobblePolicy.applies(3, Set.of(Material.STONE)));
        assertFalse(ChainedSurfaceCobblePolicy.applies(5, Set.of(Material.STONE)));
    }
}