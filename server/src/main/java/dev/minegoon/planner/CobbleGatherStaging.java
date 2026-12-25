package dev.minegoon.planner;

import dev.minegoon.ItemSet;
import org.bukkit.Material;
/** Splits cobble gathers so a stone pick is crafted from the first 3 before bulk mining. */
public final class CobbleGatherStaging {

    public static final int STONE_PICK_COBBLE = 3;
    public static final int FURNACE_COBBLE = 8;
    private static final ItemSet COBBLE_PRODUCT = ItemSet.of(java.util.Set.of(Material.COBBLESTONE,
        Material.COBBLED_DEEPSLATE));
    private static final ItemSet STONE_PICK = ItemSet.of(Material.STONE_PICKAXE);

    private CobbleGatherStaging() {
    }

    public static boolean isCobbleProduct(ItemSet output) {
        return !output.members().isEmpty()
            && output.members().stream().allMatch(CobbleGatherStaging::isCobbleMaterial);
    }

    private static boolean isCobbleMaterial(Material material) {
        return material == Material.COBBLESTONE || material == Material.COBBLED_DEEPSLATE;
    }

    public static boolean shouldBootstrapBeforeBulk(int totalCobble, boolean stonePickInStock) {
        return !stonePickInStock && totalCobble > STONE_PICK_COBBLE;
    }

    public static int bootstrapCount(int totalCobble) {
        return Math.min(STONE_PICK_COBBLE, totalCobble);
    }

    /**
     * Cobble mined after {@link #bootstrapCount} and crafting a stone pick. The
     * bootstrap three are consumed by the pick, so this phase is the full mission
     * count (plus a furnace reserve when the session plans a furnace).
     */
    public static int bulkAfterBootstrap(int missionCobble, boolean plansFurnace) {
        return missionCobble + (plansFurnace ? FURNACE_COBBLE : 0);
    }

    public static int gatherTotalIncludingFurnace(int cobbleNeeded, boolean plansFurnace) {
        return cobbleNeeded + (plansFurnace ? FURNACE_COBBLE : 0);
    }

    public static ItemSet stonePick() {
        return STONE_PICK;
    }
}