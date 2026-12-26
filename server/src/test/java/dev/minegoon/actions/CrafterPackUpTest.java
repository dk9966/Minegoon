package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CrafterPackUpTest {

    @Test
    void packUpBudgetIsShortEnoughToAvoidMultiMinuteHang() {
        assertTrue(Crafter.PACKUP_BUDGET_MS <= 15_000 && Crafter.PACKUP_BUDGET_MS >= 3_000);
        assertEquals(24, StationSites.defaultDryScanRadius());
    }

}