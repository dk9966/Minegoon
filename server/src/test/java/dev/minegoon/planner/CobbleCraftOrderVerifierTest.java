package dev.minegoon.planner;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CobbleCraftOrderVerifierTest {

    @Test
    void acceptsDeferredIronKitCobbleSequence() {
        int preIron = IronBeforeBulkCobblePolicy.preIronSurfaceCobbleWhenDeferringBulk(true);
        List<Step> steps = List.of(
            gather(Material.COBBLESTONE, CobbleGatherStaging.STONE_PICK_COBBLE),
            craft(Material.STONE_PICKAXE),
            gather(Material.COBBLESTONE, preIron),
            craft(Material.FURNACE));
        assertTrue(CobbleCraftOrderVerifier.cobbleSatisfiesToolCrafts(steps));
    }

    @Test
    void rejectsFurnaceCraftAfterOnlyBootstrapCobble() {
        List<Step> steps = List.of(
            gather(Material.COBBLESTONE, CobbleGatherStaging.STONE_PICK_COBBLE),
            craft(Material.STONE_PICKAXE),
            craft(Material.FURNACE));
        assertFalse(CobbleCraftOrderVerifier.cobbleSatisfiesToolCrafts(steps));
    }

    @Test
    void rejectsSecondStonePickWithoutMoreCobble() {
        List<Step> steps = List.of(
            gather(Material.COBBLESTONE, CobbleGatherStaging.STONE_PICK_COBBLE),
            craft(Material.STONE_PICKAXE),
            gather(Material.COBBLESTONE, CobbleGatherStaging.FURNACE_COBBLE),
            craft(Material.FURNACE),
            craft(Material.STONE_PICKAXE));
        assertFalse(CobbleCraftOrderVerifier.cobbleSatisfiesToolCrafts(steps));
    }

    private static Step.Gather gather(Material item, int count) {
        return new Step.Gather(ItemSet.of(item), Set.of(Material.STONE), count, false);
    }

    private static Step.Craft craft(Material output) {
        return new Step.Craft(ItemSet.of(output), List.of(), 1, 1);
    }
}