package dev.minegoon.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlannerCobbleDeferStateTest {

    @Test
    void restoreAfterFailedBranchBringsBackDeferredBulk() {
        PlannerCobbleDeferState live = new PlannerCobbleDeferState();
        live.planningIronGear = true;
        live.deferredBulkAmount = 48;
        PlannerCobbleDeferState saved = live.copy();

        live.planningIronGear = false;
        live.deferredBulkAmount = 0;
        live.deferredBulkMine = null;

        live.restoreFrom(saved);
        assertTrue(live.planningIronGear);
        assertEquals(48, live.deferredBulkAmount);
    }

    @Test
    void copyDoesNotShareMutableBulkAmountWithSource() {
        PlannerCobbleDeferState a = new PlannerCobbleDeferState();
        a.deferredBulkAmount = 12;
        PlannerCobbleDeferState b = a.copy();
        b.deferredBulkAmount = 0;
        assertEquals(12, a.deferredBulkAmount);
    }
}