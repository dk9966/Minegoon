package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import dev.minegoon.trips.StonePickaxeGatherPolicy;
import java.util.List;
import org.bukkit.Material;

/** When to prepend a stone pickaxe before an iron ore gather — kept testable without {@link Foreman}. */
public final class IronGatherPreparePolicy {

    private IronGatherPreparePolicy() {
    }

    public static boolean gathersIronOre(Step.Gather gather) {
        if (gather.item().contains(Material.RAW_IRON)) {
            return true;
        }
        return gather.blocks().contains(Material.IRON_ORE)
            || gather.blocks().contains(Material.DEEPSLATE_IRON_ORE);
    }

    /**
     * True when {@link Foreman} should queue stone pick supplies before mining
     * iron. False while bootstrap steps (logs, cobble, craft stone pick) are
     * already on the board.
     */
    public static boolean shouldPrependSpareStonePickaxe(Material taskGoal, Step step, int gatherCount,
                                                        boolean ironOrDiamondPick, int stonePickCount,
                                                        int totalStonePickDurability, List<Step> pendingSteps) {
        if (taskGoal != Material.IRON_INGOT || !(step instanceof Step.Gather gather)) {
            return false;
        }
        if (!gathersIronOre(gather)) {
            return false;
        }
        if (pendingStepsStonePickaxe(pendingSteps)) {
            return false;
        }
        return StonePickaxeGatherPolicy.needsSpareBeforeIronDescent(gatherCount, new StonePickaxeGatherPolicy.StonePickState(
            stonePickCount, totalStonePickDurability, totalStonePickDurability), ironOrDiamondPick);
    }

    public static boolean shouldPrependStonePickaxe(Material taskGoal, Step step, int stonePicksHeld,
                                                    int ironPicksHeld, List<Step> pendingSteps) {
        if (taskGoal != Material.IRON_INGOT || !(step instanceof Step.Gather gather)) {
            return false;
        }
        if (!gathersIronOre(gather)) {
            return false;
        }
        if (stonePicksHeld >= 1 || ironPicksHeld >= 1) {
            return false;
        }
        return !pendingStepsStonePickaxe(pendingSteps);
    }

    /** Inventory count {@link Foreman} should plan for when queuing a spare stone pick. */
    public static int spareStonePickProvisionCount(int stonePicksHeld) {
        return stonePicksHeld + 1;
    }

    /**
     * True when {@code requestedCount} exceeds held picks, so {@link Planner}
     * will schedule crafting another stone pickaxe (count {@code 1} is a no-op).
     */
    public static boolean provisionSchedulesAnotherStonePick(int stonePicksHeld, int requestedCount) {
        return requestedCount > stonePicksHeld;
    }

    static boolean pendingStepsStonePickaxe(List<Step> pendingSteps) {
        return pendingSteps.stream().anyMatch(step -> step instanceof Step.Craft craft
            && craft.output().contains(Material.STONE_PICKAXE));
    }
}