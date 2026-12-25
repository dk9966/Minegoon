package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import dev.minegoon.world.Pos;
import java.util.Collection;
import java.util.Set;
import org.bukkit.Material;

/** When surface cobble walks stall, dig down locally instead of pacing on cliffs. */
public final class ShallowCobbleGatherFallback {

    public static final long DIG_AFTER_STALL_MS = 15_000;
    public static final int DIG_AFTER_STALL_WALKS = 2;
    public static final int CLIFF_CLUSTER_SKIP_RADIUS = 2;
    private static final int STONE_PICK_COBBLE = 3;

    private ShallowCobbleGatherFallback() {
    }

    public static boolean wantsShallowCobble(Set<Material> blocks) {
        return Digging.wantsShallowCobbleGather(blocks);
    }

    public static boolean entryDigNow(long lastProgressMs, int stallWalks, long nowMs) {
        if (nowMs - lastProgressMs >= DIG_AFTER_STALL_MS) {
            return true;
        }
        return stallWalks >= DIG_AFTER_STALL_WALKS;
    }

  /** Skips the same high cliff band when walks to adjacent cells keep stalling. */
    public static void skipCliffCluster(Collection<Pos> skipped, Pos failed) {
        int y = failed.y();
        for (int dx = -CLIFF_CLUSTER_SKIP_RADIUS; dx <= CLIFF_CLUSTER_SKIP_RADIUS; dx++) {
            for (int dz = -CLIFF_CLUSTER_SKIP_RADIUS; dz <= CLIFF_CLUSTER_SKIP_RADIUS; dz++) {
                skipped.add(new Pos(failed.x() + dx, y, failed.z() + dz));
            }
        }
    }

    public static boolean bootstrapAmount(int totalWithoutPick) {
        return totalWithoutPick > STONE_PICK_COBBLE;
    }

    public static int bootstrapCobbleCount() {
        return STONE_PICK_COBBLE;
    }
}