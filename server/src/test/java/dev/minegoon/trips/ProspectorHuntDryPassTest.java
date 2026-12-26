package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ProspectorHuntDryPassTest {

    @Test
    void animalHuntAllowsEightDryFrontierPasses() {
        assertEquals(8, Prospector.animalHuntDryPassLimit());
    }
}