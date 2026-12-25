package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HomecomingAscendTest {

    @Test
    void digFirstWhenDeepWithNoSky() {
        assertTrue(Homecoming.shouldAscendByDiggingFirst(-56, 69, 0));
    }

    @Test
    void walkWhenNearSurfaceTarget() {
        assertFalse(Homecoming.shouldAscendByDiggingFirst(60, 69, 15));
    }

    @Test
    void walkWhenSkyVisibleThoughBelowTarget() {
        assertFalse(Homecoming.shouldAscendByDiggingFirst(20, 69, 14));
    }
}