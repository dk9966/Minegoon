package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ForagePoliciesTest {

    @Test
    void oceanBiomesAreDetected() {
        assertTrue(ForagePolicies.openOceanBiome("minecraft:ocean"));
        assertTrue(ForagePolicies.openOceanBiome("deep_ocean"));
        assertFalse(ForagePolicies.openOceanBiome("plains"));
        assertFalse(ForagePolicies.openOceanBiome("forest"));
    }
}