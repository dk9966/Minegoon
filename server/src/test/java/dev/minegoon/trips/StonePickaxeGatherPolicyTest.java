package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class StonePickaxeGatherPolicyTest {

    @Test
    void singleWornStonePickNeedsSpareBeforeIronDescent() {
        StonePickaxeGatherPolicy.StonePickState stone = new StonePickaxeGatherPolicy.StonePickState(1, 20, 20);
        assertTrue(StonePickaxeGatherPolicy.needsSpareBeforeIronDescent(12, stone, false));
    }

    @Test
    void twoFreshStonePicksEnoughDurability() {
        StonePickaxeGatherPolicy.StonePickState stone = new StonePickaxeGatherPolicy.StonePickState(2, 262, 131);
        assertFalse(StonePickaxeGatherPolicy.needsSpareBeforeIronDescent(12, stone, false));
    }

    @Test
    void replaceWhenRemainingAtTwenty() {
        StonePickaxeGatherPolicy.StonePickState stone = new StonePickaxeGatherPolicy.StonePickState(1, 20, 20);
        assertTrue(StonePickaxeGatherPolicy.shouldReplaceDuringGather(stone, false));
    }

    @Test
    void skipCopperDuringRawIronGather() {
        assertTrue(StonePickaxeGatherPolicy.skipCopperWhenGatheringIron(Material.COPPER_ORE, true));
        assertFalse(StonePickaxeGatherPolicy.skipCopperWhenGatheringIron(Material.IRON_ORE, true));
    }
}