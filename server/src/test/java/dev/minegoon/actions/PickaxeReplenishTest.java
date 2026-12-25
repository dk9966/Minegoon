package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void spareTargetIsOneMoreThanHeldStonePicks() {
        assertEquals(2, PickaxeReplenish.spareStonePickTargetCount(1));
        assertTrue(PickaxeReplenish.shouldCraftMoreStonePickaxes(1, 2));
        assertFalse(PickaxeReplenish.shouldCraftMoreStonePickaxes(2, 2));
    }

    @Test
    void ensurePickaxeWouldNoOpWhenOneHeldButSpareStillNeedsCraft() {
        assertTrue(PickaxeReplenish.shouldCraftMoreStonePickaxes(1,
            PickaxeReplenish.spareStonePickTargetCount(1)));
    }
}