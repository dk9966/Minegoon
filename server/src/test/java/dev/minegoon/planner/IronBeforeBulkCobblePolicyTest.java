package dev.minegoon.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class IronBeforeBulkCobblePolicyTest {

    @Test
    void defersMissionBulkWhenIronGearIsPlanned() {
        assertTrue(IronBeforeBulkCobblePolicy.deferMissionBulkToAfterIron(true, 48));
        assertFalse(IronBeforeBulkCobblePolicy.deferMissionBulkToAfterIron(false, 48));
        assertFalse(IronBeforeBulkCobblePolicy.deferMissionBulkToAfterIron(true, 0));
    }

    @Test
    void recognizesIronPipelineSteps() {
        Step.Gather iron = new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false);
        Step.Gather cobble = new Step.Gather(ItemSet.of(Material.COBBLESTONE), Set.of(Material.STONE), 48, false);
        assertTrue(IronBeforeBulkCobblePolicy.isIronPipelineStep(iron));
        assertFalse(IronBeforeBulkCobblePolicy.isIronPipelineStep(cobble));
    }

    @Test
    void bulkCobbleGatherNeedsMoreThanBootstrap() {
        Step.Gather small = new Step.Gather(ItemSet.of(Material.COBBLESTONE), Set.of(Material.STONE), 3, false);
        Step.Gather bulk = new Step.Gather(ItemSet.of(Material.COBBLESTONE), Set.of(Material.STONE), 48, false);
        assertFalse(IronBeforeBulkCobblePolicy.isBulkMissionCobbleGather(small, 3));
        assertTrue(IronBeforeBulkCobblePolicy.isBulkMissionCobbleGather(bulk, 48));
    }

    @Test
    void itemSetDetectsIronGear() {
        assertTrue(IronBeforeBulkCobblePolicy.itemSetPlansIronGear(ItemSet.of(Material.IRON_PICKAXE)));
        assertFalse(IronBeforeBulkCobblePolicy.itemSetPlansIronGear(ItemSet.of(Material.COBBLESTONE)));
    }

    @Test
    void promoteIronWhenIronJobIsBehindBulkCobbleOnBoard() {
        assertTrue(IronBeforeBulkCobblePolicy.shouldPromoteIronBeforeBulkCobble(3, 10));
        assertFalse(IronBeforeBulkCobblePolicy.shouldPromoteIronBeforeBulkCobble(10, 3));
        assertFalse(IronBeforeBulkCobblePolicy.shouldPromoteIronBeforeBulkCobble(5, 5));
    }

    @Test
    void preIronSurfaceCobbleCoversFurnaceAndSparePick() {
        assertEquals(11, IronBeforeBulkCobblePolicy.preIronSurfaceCobbleWhenDeferringBulk(true));
        assertEquals(0, IronBeforeBulkCobblePolicy.preIronSurfaceCobbleWhenDeferringBulk(false));
    }
}