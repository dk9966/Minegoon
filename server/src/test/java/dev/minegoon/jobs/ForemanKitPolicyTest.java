package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.jobs.Mission.Plan;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ForemanKitPolicyTest {

    @Test
    void skipsStoneAxeWhenMissionPlansIronSword() {
        Plan plan = new Plan(List.of("gather 5 log", "craft 1 iron_sword"), List.of(Check.have("iron_sword", 1)));
        assertTrue(ForemanKitPolicy.skipStoneAxeKit(false, plan,
            new Step.Gather(ItemSet.of(Material.COBBLESTONE), java.util.Set.of(Material.STONE), 48, false), true));
    }

    @Test
    void skipsStoneAxeOnDaytimeCobbleWhenStonePickHeld() {
        assertTrue(ForemanKitPolicy.skipStoneAxeKit(false, null,
            new Step.Gather(ItemSet.of(Material.COBBLESTONE), java.util.Set.of(Material.STONE), 48, false), true));
    }

    @Test
    void stillOffersStoneAxeAtNight() {
        assertFalse(ForemanKitPolicy.skipStoneAxeKit(true, null,
            new Step.Gather(ItemSet.of(Material.COBBLESTONE), java.util.Set.of(Material.STONE), 48, false), true));
    }

  /** Foreman must pass {@code sleeper.night()} without negation; {@code !night} disables daytime skip. */
    @Test
    void negatedNightDisablesDaytimeSkip() {
        Step.Gather cobble = new Step.Gather(ItemSet.of(Material.COBBLESTONE), java.util.Set.of(Material.STONE), 48,
            false);
        Plan plan = new Plan(List.of("craft 1 iron_pickaxe"), List.of(Check.have("iron_pickaxe", 1)));
        assertFalse(ForemanKitPolicy.skipStoneAxeKit(true, plan, cobble, true));
    }

    @Test
    void dropsRedundantTableAndWoodenPickFromProvision() {
        Step.Craft table = new Step.Craft(ItemSet.of(Material.CRAFTING_TABLE), List.of(), 1, 1);
        Step.Craft woodenPick = new Step.Craft(ItemSet.of(Material.WOODEN_PICKAXE), List.of(), 1, 1);
        assertTrue(ForemanKitPolicy.redundantProvisionStep(table, Map.of(Material.CRAFTING_TABLE, 1)));
        assertTrue(ForemanKitPolicy.redundantProvisionStep(woodenPick,
            Map.of(Material.STONE_PICKAXE, 1)));
        assertFalse(ForemanKitPolicy.redundantProvisionStep(woodenPick, Map.of()));
    }
}