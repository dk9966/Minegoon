package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Tutor.Shortfall;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ForemanSupplyTest {

    @Test
    void rawIronSkipsShovelTripSupply() {
        ItemSet shovel = ItemSet.of(Material.STONE_SHOVEL);
        Shortfall need = new Shortfall(shovel.members(), 1, false);
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, shovel, need, 2, 1));
    }

    @Test
    void rawIronKeepsPickaxeShortfallWhenNoneHeld() {
        ItemSet picks = ItemSet.of(Material.STONE_PICKAXE);
        Shortfall need = new Shortfall(picks.members(), 1, false);
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, picks, need, 0, 0));
    }

    @Test
    void stonePickaxeGoalDoesNotSkipShovel() {
        ItemSet shovel = ItemSet.of(Material.STONE_SHOVEL);
        Shortfall need = new Shortfall(shovel.members(), 1, false);
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.STONE_PICKAXE, shovel, need, 0, 0));
    }

    @Test
    void rawIronSkipsExtraTripPickaxesWhenOneHeld() {
        ItemSet anyPick = ItemSet.of(java.util.Set.of(Material.IRON_PICKAXE, Material.STONE_PICKAXE));
        Shortfall need = new Shortfall(anyPick.members(), 2, true);
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, anyPick, need, 1, 1));
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, anyPick, need, 0, 1));
    }
}