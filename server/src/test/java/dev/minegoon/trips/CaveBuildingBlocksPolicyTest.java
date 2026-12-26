package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CaveBuildingBlocksPolicyTest {

    @Test
    void needsTopUpForIronOreGatherWithFewBlocks() {
        Step.Gather iron = new Step.Gather(
            ItemSet.of(Material.RAW_IRON),
            Set.of(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE),
            1,
            false);
        assertTrue(CaveBuildingBlocksPolicy.needsTopUp(iron, 0));
        assertTrue(CaveBuildingBlocksPolicy.needsTopUp(iron, 7));
        assertFalse(CaveBuildingBlocksPolicy.needsTopUp(iron, 8));
    }

    @Test
    void skipsTopUpForCobbleOnSurface() {
        Step.Gather cobble = new Step.Gather(
            ItemSet.of(Material.COBBLESTONE),
            Set.of(Material.STONE),
            8,
            false);
        assertFalse(CaveBuildingBlocksPolicy.needsTopUp(cobble, 0));
    }

    @Test
    void recognizesOreBlocks() {
        assertTrue(CaveBuildingBlocksPolicy.isOreBlock(Material.DEEPSLATE_IRON_ORE));
        assertFalse(CaveBuildingBlocksPolicy.isOreBlock(Material.STONE));
        assertFalse(CaveBuildingBlocksPolicy.isOreBlock(Material.COBBLESTONE));
    }

    @Test
    void topUpWaitsUntilUnderground() {
        assertFalse(Gatherer.shouldTopUpCaveBlocks(70, 72, 0, false, true));
        assertTrue(Gatherer.shouldTopUpCaveBlocks(50, 72, 0, false, true));
        assertFalse(Gatherer.shouldTopUpCaveBlocks(50, 72, 0, true, true));
    }

    @Test
    void topUpBudgetStaysOutsideGatherTargetWatch() {
        assertTrue(CaveBuildingBlocksPolicy.TOP_UP_BUDGET_MS > 0);
        assertTrue(CaveBuildingBlocksPolicy.TOP_UP_BUDGET_MS <= 15_000L);
    }

    @Test
    void topUpAcceptsStoneForIronOreGatherNotHarvestTargets() {
        Step.Gather iron = new Step.Gather(
            ItemSet.of(Material.RAW_IRON),
            Set.of(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE),
            1,
            false);
        Set<Material> ironHarvestTargets = iron.blocks();
        assertFalse(ironHarvestTargets.contains(Material.STONE));

        Set<Material> topUpHarvestable = Set.of(Material.STONE, Material.DEEPSLATE, Material.TUFF);
        assertTrue(CaveBuildingBlocksPolicy.acceptsTopUpCandidate(Material.STONE, topUpHarvestable));
        assertTrue(CaveBuildingBlocksPolicy.acceptsTopUpCandidate(Material.DEEPSLATE, topUpHarvestable));
        assertFalse(CaveBuildingBlocksPolicy.acceptsTopUpCandidate(Material.STONE, ironHarvestTargets));
        assertFalse(CaveBuildingBlocksPolicy.acceptsTopUpCandidate(Material.IRON_ORE, topUpHarvestable));
    }
}