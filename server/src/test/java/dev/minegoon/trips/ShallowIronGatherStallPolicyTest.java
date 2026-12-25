package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ShallowIronGatherStallPolicyTest {

    @Test
    void forcesProspectWhenHighAndStalledOnIron() {
        Step.Gather iron = new Step.Gather(ItemSet.of(Material.RAW_IRON), Set.of(Material.IRON_ORE), 12, false);
        long now = 100_000;
        assertFalse(ShallowIronGatherStallPolicy.shouldForceProspect(iron, 58, now - 30_000, now));
        assertTrue(ShallowIronGatherStallPolicy.shouldForceProspect(iron, 58, now - 45_000, now));
        assertFalse(ShallowIronGatherStallPolicy.shouldForceProspect(iron, 20, now - 45_000, now));
    }
}