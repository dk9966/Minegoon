package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BuilderShelterMaterialsTest {

    @Test
    void craftsLogsIntoPlanksForRemainingShell() {
        assertEquals(64, Builder.planksAfterCraftingLogs(32, 16, 64));
    }

    @Test
    void stopsWhenNeedMet() {
        assertEquals(40, Builder.planksAfterCraftingLogs(32, 16, 40));
    }
}