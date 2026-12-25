package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import org.bukkit.Material;

/** Surface log vision and in-place chop rules (jungle-tolerant). */
public final class LogGatherReachPolicy {

    public static final int MAX_LOG_ABOVE_FEET = 2;
    public static final int MAX_FLOATING_CANOPY_ABOVE_FEET = 4;
    public static final long MAX_TARGET_ATTEMPT_MS = 28_000;
    public static final long STALL_LOG_MS = GatherTargetPolicy.STALL_WITHOUT_PROGRESS_MS;
    private static final int MAX_TRUNK_SCAN_DOWN = 32;
    private static final int GROUND_SCAN_BELOW_FOOT = 8;

    private LogGatherReachPolicy() {
    }

    public static boolean withinTrunkHeightBand(Pos feet, Pos log) {
        int dy = log.y() - feet.y();
        return dy <= MAX_LOG_ABOVE_FEET && dy >= -2;
    }

    /** Vision filter: grounded trunk, not bot height or mining reach. Leaves/vines on the trunk are OK. */
    public static boolean acceptableLogGatherCandidate(BlockReader live, Pos seenLog) {
        if (!isLogMaterial(live.type(seenLog.x(), seenLog.y(), seenLog.z()))) {
            return false;
        }
        Pos trunkFoot = lowestLogTrunk(live, seenLog);
        return acceptableGroundedTrunk(live, trunkFoot);
    }

    public static boolean acceptableLogGatherCandidate(BlockReader live, Pos seenLog, Pos trunkFoot) {
        if (!isLogMaterial(live.type(seenLog.x(), seenLog.y(), seenLog.z()))) {
            return false;
        }
        return acceptableGroundedTrunk(live, trunkFoot);
    }

    static boolean acceptableGroundedTrunk(BlockReader live, Pos trunkFoot) {
        if (!isLogMaterial(live.type(trunkFoot.x(), trunkFoot.y(), trunkFoot.z()))) {
            return false;
        }
        return trunkHasGroundSupport(live, trunkFoot);
    }

    /**
     * After walking: mine if reachable; only refuse a canopy block far above feet when no lower trunk is
     * mineable from here.
     */
    public static boolean mineableTrunkLogFromFeet(BlockReader live, Pos feet, Pos log) {
        if (!isLogMaterial(live.type(log.x(), log.y(), log.z()))) {
            return false;
        }
        if (onlyFloatingCanopyChop(live, feet, log)) {
            return false;
        }
        return GatherReach.canMineFromFeet(live, feet, log);
    }

    static boolean onlyFloatingCanopyChop(BlockReader live, Pos feet, Pos log) {
        int dy = log.y() - feet.y();
        if (dy <= MAX_FLOATING_CANOPY_ABOVE_FEET) {
            return false;
        }
        Pos trunkFoot = lowestLogTrunk(live, log);
        if (!trunkHasGroundSupport(live, trunkFoot)) {
            return true;
        }
        int low = Math.max(trunkFoot.y(), feet.y() - 2);
        int high = Math.min(log.y() - 1, feet.y() + MAX_FLOATING_CANOPY_ABOVE_FEET);
        for (int y = low; y <= high; y++) {
            if (isLogMaterial(live.type(log.x(), y, log.z()))) {
                return false;
            }
        }
        return true;
    }

    public static Pos lowestLogTrunk(BlockReader live, Pos logBlock) {
        Material type = live.type(logBlock.x(), logBlock.y(), logBlock.z());
        if (!isLogMaterial(type)) {
            return logBlock;
        }
        Pos foot = logBlock;
        int scanned = 0;
        while (scanned++ < MAX_TRUNK_SCAN_DOWN) {
            Material below = live.type(foot.x(), foot.y() - 1, foot.z());
            if (!isLogMaterial(below)) {
                break;
            }
            foot = foot.offset(0, -1, 0);
        }
        return foot;
    }

    /** Prefer trunks away from vine curtains so routes avoid jungle climb traps. */
    public static double vineWalkPenalty(BlockReader live, Pos seenLog) {
        Pos trunkFoot = lowestLogTrunk(live, seenLog);
        int top = Math.max(trunkFoot.y(), seenLog.y()) + 1;
        double penalty = 0;
        for (int y = trunkFoot.y(); y <= top; y++) {
            if (foliageBlock(live.type(trunkFoot.x(), y, trunkFoot.z()))) {
                penalty += 4_000;
            }
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Material side = live.type(trunkFoot.x() + d[0], y, trunkFoot.z() + d[1]);
                if (side != null && "VINE".equals(side.name())) {
                    penalty += 6_000;
                }
            }
        }
        if (!trunkOnCleanGround(live, trunkFoot)) {
            penalty += 10_000;
        }
        return penalty;
    }

    private static boolean trunkOnCleanGround(BlockReader live, Pos trunkFoot) {
        for (int y = trunkFoot.y() - 1; y >= trunkFoot.y() - 4; y--) {
            Material below = live.type(trunkFoot.x(), y, trunkFoot.z());
            if (isLogMaterial(below)) {
                continue;
            }
            if (isAirMaterial(below) || foliageBlock(below)) {
                continue;
            }
            return true;
        }
        return false;
    }

    static boolean trunkHasGroundSupport(BlockReader live, Pos trunkFoot) {
        for (int y = trunkFoot.y() - 1; y >= trunkFoot.y() - GROUND_SCAN_BELOW_FOOT; y--) {
            Material below = live.type(trunkFoot.x(), y, trunkFoot.z());
            if (isLogMaterial(below)) {
                continue;
            }
            if (isAirMaterial(below) || foliageBlock(below)) {
                continue;
            }
            if (naturalGround(below)) {
                return true;
            }
        }
        return false;
    }

    static boolean isLogMaterial(Material type) {
        if (type == null || isAirMaterial(type)) {
            return false;
        }
        String name = type.name();
        return name.endsWith("_LOG") || name.endsWith("_WOOD");
    }

    private static boolean foliageBlock(Material type) {
        if (type == null || isAirMaterial(type)) {
            return false;
        }
        String name = type.name();
        return name.endsWith("_LEAVES")
            || "VINE".equals(name)
            || "GLOW_LICHEN".equals(name);
    }

    private static boolean naturalGround(Material type) {
        try {
            return Blocks.ground(type);
        } catch (Throwable registryMissing) {
            return solidWithoutRegistry(type);
        }
    }

    private static boolean isAirMaterial(Material type) {
        if (type == null) {
            return true;
        }
        String name = type.name();
        return "AIR".equals(name) || "VOID_AIR".equals(name) || "CAVE_AIR".equals(name);
    }

    private static boolean solidWithoutRegistry(Material type) {
        String name = type.name();
        return !isAirMaterial(type)
            && !name.endsWith("_LEAVES")
            && !name.endsWith("_LOG")
            && !name.endsWith("_WOOD");
    }
}