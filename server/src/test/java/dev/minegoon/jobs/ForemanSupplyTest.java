package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Tutor.Shortfall;
import dev.minegoon.knowledge.Knowledge;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ForemanSupplyTest {

    @Test
    void rawIronSkipsShovelTripSupply() {
        ItemSet shovel = ItemSet.of(Material.STONE_SHOVEL);
        Shortfall need = new Shortfall(shovel.members(), 1, false);
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, "raw_iron", shovel, need, 2, 1, false));
    }

    @Test
    void rawIronKeepsPickaxeShortfallWhenNoneHeld() {
        ItemSet picks = ItemSet.of(Material.STONE_PICKAXE);
        Shortfall need = new Shortfall(picks.members(), 1, false);
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, "raw_iron", picks, need, 0, 0, false));
    }

    @Test
    void stonePickaxeGoalDoesNotSkipShovel() {
        ItemSet shovel = ItemSet.of(Material.STONE_SHOVEL);
        Shortfall need = new Shortfall(shovel.members(), 1, false);
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.STONE_PICKAXE, "cobblestone", shovel, need, 0, 0,
            false));
    }

    @Test
    void rawIronSkipsExtraTripPickaxesWhenOneHeld() {
        ItemSet anyPick = ItemSet.of(java.util.Set.of(Material.IRON_PICKAXE, Material.STONE_PICKAXE));
        Shortfall need = new Shortfall(anyPick.members(), 2, true);
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, "iron_ore", anyPick, need, 1, 1, false));
        assertFalse(TripSupplyRules.skipIronTripShortfall(Material.RAW_IRON, "iron_ore", anyPick, need, 0, 1, false));
    }

    @Test
    void ironPickaxeGoalOnRawIronTripSkipsAllMineKitToolsWithStonePick() {
        ItemSet anyPick = ItemSet.of(Set.of(Material.IRON_PICKAXE, Material.STONE_PICKAXE, Material.COPPER_PICKAXE));
        ItemSet anyAxe = ItemSet.of(Set.of(Material.STONE_AXE, Material.COPPER_AXE));
        ItemSet anyShovel = ItemSet.of(Set.of(Material.STONE_SHOVEL, Material.COPPER_SHOVEL));
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.IRON_PICKAXE, "raw_iron", anyPick,
            new Shortfall(anyPick.members(), 2, true), 2, 0, true));
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.IRON_PICKAXE, "raw_iron", anyAxe,
            new Shortfall(anyAxe.members(), 1, false), 2, 0, true));
        assertTrue(TripSupplyRules.skipIronTripShortfall(Material.IRON_PICKAXE, "raw_iron", anyShovel,
            new Shortfall(anyShovel.members(), 1, false), 2, 0, true));
    }

    @Test
    void gatherCobbleWithStonePickQueuesNoExtraMineTripTools() throws IOException {
        Knowledge knowledge;
        try (var yaml = new InputStreamReader(
            ForemanSupplyTest.class.getResourceAsStream("/knowledge.yml"), StandardCharsets.UTF_8)) {
            knowledge = Knowledge.read(yaml);
        }
        Tutor tutor = new Tutor(knowledge, null, null, null, null, null, null, biome -> true, null, null, null);
        Tutor.Trip trip = new Tutor.Trip("cobblestone", 3);
        Map<Material, Integer> inv = Map.of(Material.STONE_PICKAXE, 1);
        List<Shortfall> queued = tutor.missingSupplies(trip, List.of(), true, inv).stream()
            .filter(shortfall -> !TripSupplyRules.skipCobbleTripShortfall(trip.subject(),
                ItemSet.of(shortfall.items()), true))
            .toList();
        assertTrue(queued.isEmpty(), () -> "unexpected trip supplies: " + queued);
    }

    @Test
    void beforeGatherRawIronWithStonePickQueuesNoExtraMineTripTools() throws IOException {
        Knowledge knowledge;
        try (var yaml = new InputStreamReader(
            ForemanSupplyTest.class.getResourceAsStream("/knowledge.yml"), StandardCharsets.UTF_8)) {
            knowledge = Knowledge.read(yaml);
        }
        Tutor tutor = new Tutor(knowledge, null, null, null, null, null, null, biome -> true, null, null, null);
        Tutor.Trip trip = new Tutor.Trip("raw_iron", 6);
        Map<Material, Integer> inv = Map.of(Material.STONE_PICKAXE, 1, Material.WOODEN_PICKAXE, 1);
        int pickaxesHeld = 2;
        List<Shortfall> queued = tutor.missingSupplies(trip, List.of(), true, inv).stream()
            .filter(shortfall -> !TripSupplyRules.skipIronTripShortfall(Material.IRON_PICKAXE, trip.subject(),
                ItemSet.of(shortfall.items()), shortfall, pickaxesHeld, 0, true))
            .toList();
        assertTrue(queued.isEmpty(), () -> "unexpected trip supplies: " + queued);
    }
}