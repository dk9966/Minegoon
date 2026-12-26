package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;

/** Keeps a few placeable blocks while mining underground ores. */
public final class CaveBuildingBlocksPolicy {

    public static final int MIN_BLOCKS = 8;
    public static final int TARGET_BLOCKS = 12;
    /** Wall-clock budget for pre-target cave block top-up; must not run under a gather target watch. */
    public static final long TOP_UP_BUDGET_MS = 12_000L;
    /** Feet must be at least this far below open surface before cave block top-up runs. */
    public static final int UNDER_SURFACE_DEPTH = 8;

    public static final Set<Material> TOP_UP_BLOCKS = EnumSet.of(
        Material.STONE, Material.DEEPSLATE, Material.TUFF, Material.COBBLED_DEEPSLATE);

    private static final Set<Material> ORE_PRODUCTS = Set.of(
        Material.RAW_IRON, Material.RAW_COPPER, Material.RAW_GOLD, Material.COAL,
        Material.DIAMOND, Material.EMERALD, Material.LAPIS_LAZULI, Material.REDSTONE,
        Material.QUARTZ, Material.IRON_INGOT);

    private CaveBuildingBlocksPolicy() {
    }

    public static boolean needsTopUp(Step.Gather gather, int buildingBlocksHeld) {
        if (buildingBlocksHeld >= MIN_BLOCKS) {
            return false;
        }
        return deepOreGather(gather);
    }

    public static boolean deepOreGather(Step.Gather gather) {
        if (gather.item().members().stream().anyMatch(ORE_PRODUCTS::contains)) {
            return true;
        }
        return gather.blocks().stream().anyMatch(CaveBuildingBlocksPolicy::isOreBlock);
    }

    /** Whether {@code block} is a top-up candidate the helper may mine with {@code harvestableTopUp}. */
    public static boolean acceptsTopUpCandidate(Material block, Set<Material> harvestableTopUp) {
        return TOP_UP_BLOCKS.contains(block) && harvestableTopUp.contains(block);
    }

    public static boolean isOreBlock(Material block) {
        if (block == null) {
            return false;
        }
        String name = block.name();
        return name.endsWith("_ORE") || name.contains("DEEPSLATE") && name.contains("ORE");
    }
}