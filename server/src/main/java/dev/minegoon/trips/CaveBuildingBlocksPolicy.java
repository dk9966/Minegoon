package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;

/** Keeps a few placeable blocks while mining underground ores. */
public final class CaveBuildingBlocksPolicy {

    public static final int MIN_BLOCKS = 8;
    public static final int TARGET_BLOCKS = 12;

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

    public static boolean isOreBlock(Material block) {
        if (block == null) {
            return false;
        }
        String name = block.name();
        return name.endsWith("_ORE") || name.contains("DEEPSLATE") && name.contains("ORE");
    }
}