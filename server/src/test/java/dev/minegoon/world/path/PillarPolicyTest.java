package dev.minegoon.world.path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PillarPolicyTest {

    @Test
    void requiresMinimumPlaceBlocks() {
        assertFalse(PillarPolicy.allowPillars(3, true, false));
        assertTrue(PillarPolicy.allowPillars(4, true, false));
    }

    @Test
    void respectsAvoidFlag() {
        assertFalse(PillarPolicy.allowPillars(64, true, true));
    }
}