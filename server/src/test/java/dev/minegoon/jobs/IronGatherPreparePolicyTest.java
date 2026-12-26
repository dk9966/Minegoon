package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class IronGatherPreparePolicyTest {

    @Test
    void ironIngotKitBootstrapDoesNotPrependStonePickWhileGatheringLogs() {
        Step.Gather logs = new Step.Gather(ItemSet.of(Material.OAK_LOG),
            Set.of(Material.OAK_LOG, Material.BIRCH_LOG), 5, false);
        Step.Craft stonePick = new Step.Craft(ItemSet.of(Material.STONE_PICKAXE), List.of(), 1, 1);
        List<Step> kitPlan = List.of(logs, stonePick,
            new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false));
        assertFalse(IronGatherPreparePolicy.shouldPrependStonePickaxe(Material.IRON_INGOT, logs, 0, 0,
            kitPlan));
    }

    @Test
    void rawIronGatherWithoutPickOrPlanNeedsStonePick() {
        Step.Gather rawIron = new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false);
        assertTrue(IronGatherPreparePolicy.shouldPrependStonePickaxe(Material.IRON_INGOT, rawIron, 0, 0, List.of()));
    }

    @Test
    void rawIronGatherSkipsWhenStonePickAlreadyOnBoard() {
        Step.Gather rawIron = new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false);
        Step.Craft stonePick = new Step.Craft(ItemSet.of(Material.STONE_PICKAXE), List.of(), 1, 1);
        assertFalse(IronGatherPreparePolicy.shouldPrependStonePickaxe(Material.IRON_INGOT, rawIron, 0, 0,
            List.of(stonePick, rawIron)));
    }

    @Test
    void spareStonePickPrependsWhenOnePickLowDurability() {
        Step.Gather rawIron = new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false);
        assertTrue(IronGatherPreparePolicy.shouldPrependSpareStonePickaxe(Material.IRON_INGOT, rawIron, 12, false, 1,
            20, List.of()));
    }

    @Test
    void spareStonePickProvisionCountIsHeldPlusOne() {
        assertTrue(IronGatherPreparePolicy.spareStonePickProvisionCount(1) == 2);
    }

    @Test
    void spareStonePickPlansCraftWhenOneAlreadyHeld() {
        assertFalse(IronGatherPreparePolicy.provisionSchedulesAnotherStonePick(1, 1),
            "requesting count 1 while holding one pick matches Planner.need shortfall zero");
        int spareTarget = IronGatherPreparePolicy.spareStonePickProvisionCount(1);
        assertTrue(IronGatherPreparePolicy.provisionSchedulesAnotherStonePick(1, spareTarget));
    }
}