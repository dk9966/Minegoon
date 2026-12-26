package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class TripSupplyRulesTest {

    @Test
    void cobbleTripSkipsAxeWhenStonePickHeld() {
        assertTrue(TripSupplyRules.skipCobbleTripShortfall("cobblestone", ItemSet.of(Material.STONE_AXE), true));
        assertFalse(TripSupplyRules.skipCobbleTripShortfall("cobblestone", ItemSet.of(Material.STONE_AXE), false));
    }

    @Test
    void skipsExtraFoodPackingWhenGoalIsCookedBeef() {
        assertTrue(TripSupplyRules.skipEdibleGoalTripShortfall("cooked_beef", "cooked_beef|beef"));
    }

    @Test
    void stillPacksFoodForNonEdibleGoals() {
        assertFalse(TripSupplyRules.skipEdibleGoalTripShortfall("diamond", "cooked_beef|beef"));
    }
}