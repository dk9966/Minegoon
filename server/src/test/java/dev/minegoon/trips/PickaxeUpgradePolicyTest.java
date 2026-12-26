package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class PickaxeUpgradePolicyTest {

    @Test
    void upgradesWhenCobbleAndSticksReady() {
        assertTrue(PickaxeUpgradePolicy.upgradeWoodenBeforeBreak(Material.WOODEN_PICKAXE, 3, 2));
        assertFalse(PickaxeUpgradePolicy.upgradeWoodenBeforeBreak(Material.STONE_PICKAXE, 10, 8));
        assertFalse(PickaxeUpgradePolicy.upgradeWoodenBeforeBreak(Material.WOODEN_PICKAXE, 2, 8));
    }
}