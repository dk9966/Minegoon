package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import org.bukkit.Material;
/** Prefer trunk logs the bot can reach without canopy/vine scavenger hunts. */
public final class LogGatherReachPolicy {

    public static final int MAX_LOG_ABOVE_FEET = 2;
    public static final long MAX_TARGET_ATTEMPT_MS = 12_000;
    public static final long STALL_LOG_MS = 12_000;

    private LogGatherReachPolicy() {
    }

    public static boolean withinTrunkHeightBand(Pos feet, Pos log) {
        int dy = log.y() - feet.y();
        return dy <= MAX_LOG_ABOVE_FEET && dy >= -2;
    }

    /**
     * Vision / prospect filter before walking to a tree — height and canopy only,
     * not mining reach (the bot may walk 15+ blocks to the trunk).
     */
    public static boolean acceptableLogGatherCandidate(BlockReader live, Pos feet, Pos log) {
        if (!withinTrunkHeightBand(feet, log)) {
            return false;
        }
        return !canopyBlocked(live, feet, log);
    }

    /** In-place chop: must be a good candidate and within mining reach from current feet. */
    public static boolean mineableTrunkLogFromFeet(BlockReader live, Pos feet, Pos log) {
        if (!acceptableLogGatherCandidate(live, feet, log)) {
            return false;
        }
        return GatherReach.canMineFromFeet(live, feet, log);
    }

    /** Leaves or vines directly above feet between bot and a high log — skip canopy targets. */
    static boolean canopyBlocked(BlockReader live, Pos feet, Pos log) {
        if (log.y() <= feet.y() + 1) {
            return false;
        }
        int minY = Math.min(feet.y() + 1, log.y());
        int maxY = Math.max(feet.y() + 1, log.y() - 1);
        for (int y = minY; y <= maxY; y++) {
            Material type = live.type(log.x(), y, log.z());
            if (foliageBlock(type)) {
                return true;
            }
        }
        return false;
    }

    private static boolean foliageBlock(Material type) {
        if (type == null || type.isAir()) {
            return false;
        }
        String name = type.name();
        return name.endsWith("_LEAVES") || type == Material.VINE || type == Material.GLOW_LICHEN;
    }
}