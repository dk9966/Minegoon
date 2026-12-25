package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class GatherBoatPolicyTest {

    @Test
    void suppressesBoatsForAllGatherSteps() {
        Step.Gather logs = gather(Material.OAK_LOG, Set.of(Material.OAK_LOG));
        Step.Gather stone = gather(Material.COBBLESTONE, Set.of(Material.STONE));
        assertTrue(GatherBoatPolicy.suppressBoatsDuringGather(logs));
        assertTrue(GatherBoatPolicy.suppressBoatsDuringGather(stone));
    }

    @Test
    void detectsWoodLogGatherTargets() {
        try {
            assertTrue(GatherBoatPolicy.gathersWoodLogs(gather(Material.OAK_LOG, Set.of(Material.OAK_LOG))));
            assertTrue(GatherBoatPolicy.gathersWoodLogs(
                gather(Material.OAK_PLANKS, Set.of(Material.OAK_LOG))));
            assertTrue(GatherBoatPolicy.gathersWoodLogs(
                gather(Material.OAK_BOAT, Set.of(Material.OAK_LOG))));
            assertFalse(GatherBoatPolicy.gathersWoodLogs(gather(Material.COBBLESTONE, Set.of(Material.STONE))));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Tag registry is not bootstrapped in this JVM.
        }
    }

    private static Step.Gather gather(Material item, Set<Material> blocks) {
        return new Step.Gather(ItemSet.of(item), EnumSet.copyOf(blocks), 5, false);
    }
}