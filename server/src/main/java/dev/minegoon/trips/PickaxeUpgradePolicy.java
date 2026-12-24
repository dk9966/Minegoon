package dev.minegoon.trips;

import org.bukkit.Material;

/** When a wooden pick should be replaced with stone before it breaks. */
public final class PickaxeUpgradePolicy {

    private PickaxeUpgradePolicy() {
    }

    public static boolean upgradeWoodenBeforeBreak(Material worn, int cobblestone, int sticks) {
        return worn == Material.WOODEN_PICKAXE && cobblestone >= 3 && sticks >= 2;
    }

    public static boolean bulkCobbleNeedsStonePick(int gatherCount) {
        return gatherCount >= 12;
    }
}