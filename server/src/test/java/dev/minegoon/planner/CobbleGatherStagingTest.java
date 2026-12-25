package dev.minegoon.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CobbleGatherStagingTest {

    @Test
    void splitsFiftyNineIntoBootstrapAndBulk() {
        assertTrue(CobbleGatherStaging.shouldBootstrapBeforeBulk(59, false));
        assertEquals(3, CobbleGatherStaging.bootstrapCount(59));
        assertEquals(56, CobbleGatherStaging.bulkAfterBootstrap(59));
    }

    @Test
    void noBootstrapWhenPickAlreadyHeld() {
        assertFalse(CobbleGatherStaging.shouldBootstrapBeforeBulk(59, true));
    }

    @Test
    void recognizesCobbleProduct() {
        assertTrue(CobbleGatherStaging.isCobbleProduct(ItemSet.of(Material.COBBLESTONE)));
    }

    @Test
    void reservesFurnaceCobbleOnTopOfMissionTarget() {
        assertEquals(56, CobbleGatherStaging.gatherTotalIncludingFurnace(48, true));
        assertEquals(48, CobbleGatherStaging.gatherTotalIncludingFurnace(48, false));
    }
}