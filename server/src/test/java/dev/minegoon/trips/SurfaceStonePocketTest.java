package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SurfaceStonePocketTest {

    @Test
    void bulkGatherUsesLongerPocket() {
        assertEquals(32, SurfaceStonePocket.pocketLength(48));
        assertEquals(SurfaceStonePocket.DEFAULT_LENGTH, SurfaceStonePocket.pocketLength(3));
    }
}