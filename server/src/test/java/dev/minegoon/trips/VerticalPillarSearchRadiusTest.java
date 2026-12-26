package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VerticalPillarSearchRadiusTest {

    @Test
    void safeColumnSearchUsesRadiusFour() {
        assertEquals(4, VerticalPillarAscent.safeColumnSearchRadius());
    }
}