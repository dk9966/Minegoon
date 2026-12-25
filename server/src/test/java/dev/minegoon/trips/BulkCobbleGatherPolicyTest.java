package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class BulkCobbleGatherPolicyTest {

    @Test
    void bulkOrderMatchesEntryTunnelThreshold() {
        assertTrue(BulkCobbleGatherPolicy.bulkOrder(56, Set.of(Material.STONE, Material.COBBLESTONE)));
        assertFalse(BulkCobbleGatherPolicy.bulkOrder(8, Set.of(Material.STONE)));
    }

    @Test
    void tunnelOnlyLoopForBulkOrders() {
        assertTrue(BulkCobbleGatherPolicy.tunnelOnlyLoop(true));
        assertFalse(BulkCobbleGatherPolicy.tunnelOnlyLoop(false));
    }
}