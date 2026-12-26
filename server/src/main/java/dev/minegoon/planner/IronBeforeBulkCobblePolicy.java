package dev.minegoon.planner;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import org.bukkit.Material;
import org.bukkit.Tag;

/** Iron gear before bulk surface cobble — underground iron mining yields cobble naturally. */
public final class IronBeforeBulkCobblePolicy {

    private IronBeforeBulkCobblePolicy() {
    }

    public static boolean itemPlansIronGear(Material material) {
        return material == Material.RAW_IRON || material == Material.IRON_INGOT
            || material == Material.IRON_PICKAXE || material == Material.IRON_SWORD
            || material == Material.IRON_AXE || material == Material.IRON_SHOVEL
            || material == Material.SHIELD;
    }

    public static boolean itemSetPlansIronGear(ItemSet items) {
        return items.members().stream().anyMatch(IronBeforeBulkCobblePolicy::itemPlansIronGear);
    }

    public static boolean isIronPipelineStep(Step step) {
        return switch (step) {
            case Step.Gather gather -> gather.item().contains(Material.RAW_IRON)
                || gather.blocks().contains(Material.IRON_ORE)
                || gather.blocks().contains(Material.DEEPSLATE_IRON_ORE);
            case Step.Smelt smelt -> smelt.output().contains(Material.IRON_INGOT);
            case Step.Craft craft -> craft.output().contains(Material.IRON_PICKAXE)
                || craft.output().contains(Material.IRON_SWORD)
                || craft.output().contains(Material.IRON_AXE)
                || craft.output().contains(Material.SHIELD);
            default -> false;
        };
    }

    public static boolean isBulkMissionCobbleGather(Step step, int count) {
        if (!(step instanceof Step.Gather gather)) {
            return false;
        }
        if (!gather.item().contains(Material.COBBLESTONE) && !gather.item().contains(Material.COBBLED_DEEPSLATE)) {
            return false;
        }
        return count > CobbleGatherStaging.STONE_PICK_COBBLE;
    }

    /**
     * When true, {@link Planner} should append the mission cobble count after iron
     * steps instead of mining it on the surface first.
     */
    public static boolean deferMissionBulkToAfterIron(boolean planningIronGear, int missionCobbleCount) {
        return planningIronGear && missionCobbleCount > 0;
    }

    public static int cobbleForFurnaceBeforeIron(boolean sessionPlansFurnace) {
        return sessionPlansFurnace ? CobbleGatherStaging.FURNACE_COBBLE : 0;
    }

    /**
     * Surface cobble mined before iron when bulk mission cobble is deferred: furnace
     * plus a spare stone pick for descent ({@link CobbleGatherStaging#STONE_PICK_COBBLE} each).
     */
    public static int preIronSurfaceCobbleWhenDeferringBulk(boolean planningIronGear) {
        if (!planningIronGear) {
            return 0;
        }
        return CobbleGatherStaging.FURNACE_COBBLE + CobbleGatherStaging.STONE_PICK_COBBLE;
    }

    /**
     * True when {@link dev.minegoon.jobs.Foreman} should run iron before the bulk
     * cobble job at {@code bulkCobblePosition}.
     */
    public static boolean shouldPromoteIronBeforeBulkCobble(int bulkCobblePosition, int ironJobPosition) {
        return ironJobPosition > bulkCobblePosition;
    }
}