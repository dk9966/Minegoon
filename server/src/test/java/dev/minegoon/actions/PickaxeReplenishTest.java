package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PickaxeReplenishTest {

    @Test
    void detectsNeedsPickaxeRouteFailure() {
        assertTrue(PickaxeReplenish.needsPickaxeFailure("failed mine -24 -37 11: needs a pickaxe to mine deepslate"));
    }

    @Test
    void ignoresUnrelatedMineFailures() {
        assertFalse(PickaxeReplenish.needsPickaxeFailure("lava behind stone at 0 0 0"));
    }
}