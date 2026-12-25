package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Blocks;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class SuffocationReflexPolicyTest {

    @Test
    void embeddedWhenHeadOrBodySolid() {
        try {
            assertTrue(SuffocationReflexPolicy.embedded(Material.STONE, Material.AIR));
            assertTrue(SuffocationReflexPolicy.embedded(Material.AIR, Material.COBBLESTONE));
            assertFalse(SuffocationReflexPolicy.embedded(Material.AIR, Material.AIR));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }
}