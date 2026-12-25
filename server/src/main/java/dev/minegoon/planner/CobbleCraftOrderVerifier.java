package dev.minegoon.planner;

import dev.minegoon.jobs.Step;
import java.util.List;
import org.bukkit.Material;

/** Simulates cobble pickups so craft steps never run with missing ingredients. */
public final class CobbleCraftOrderVerifier {

    private CobbleCraftOrderVerifier() {
    }

    public static boolean cobbleSatisfiesToolCrafts(List<Step> steps) {
        int cobble = 0;
        for (Step step : steps) {
            if (step instanceof Step.Gather gather
                && (gather.item().contains(Material.COBBLESTONE)
                    || gather.item().contains(Material.COBBLED_DEEPSLATE))) {
                cobble += gather.count();
                continue;
            }
            if (step instanceof Step.Craft craft && craft.output().contains(Material.STONE_PICKAXE)) {
                if (cobble < CobbleGatherStaging.STONE_PICK_COBBLE) {
                    return false;
                }
                cobble -= CobbleGatherStaging.STONE_PICK_COBBLE;
                continue;
            }
            if (step instanceof Step.Craft craft && craft.output().contains(Material.FURNACE)) {
                if (cobble < CobbleGatherStaging.FURNACE_COBBLE) {
                    return false;
                }
                cobble -= CobbleGatherStaging.FURNACE_COBBLE;
            }
        }
        return true;
    }
}