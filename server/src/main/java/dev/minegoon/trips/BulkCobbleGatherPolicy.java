package dev.minegoon.trips;

import java.util.Set;
import org.bukkit.Material;

/** Bulk cobble orders should mine in a local tunnel, not surface vision scans. */
public final class BulkCobbleGatherPolicy {

    private BulkCobbleGatherPolicy() {
    }

    public static boolean bulkOrder(int gatherTarget, Set<Material> blocks) {
        return BulkCobbleEntryTunnel.applies(gatherTarget, blocks);
    }

    /** When true, the gather loop should not run surface candidate rescans or shallow passes. */
    public static boolean tunnelOnlyLoop(boolean bulkOrder) {
        return bulkOrder;
    }
}