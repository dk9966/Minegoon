package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import org.bukkit.Material;

/** Prefer grounded trunk trees for gather; mining reach only after walking there. */
public final class LogGatherReachPolicy {

    public static final int MAX_LOG_ABOVE_FEET = 2;
    public static final long MAX_TARGET_ATTEMPT_MS = 12_000;
    public static final long STALL_LOG_MS = 12_000;
    private static final int MAX_TRUNK_SCAN_DOWN = 32;

    private LogGatherReachPolicy() {
    }

    public static boolean withinTrunkHeightBand(Pos feet, Pos log) {
        int dy = log.y() - feet.y();
        return dy <= MAX_LOG_ABOVE_FEET && dy >= -2;
    }

    /** Vision filter: grounded trunk at {@code trunkFoot}, not bot-relative height or mining reach. */
    public static boolean acceptableLogGatherCandidate(BlockReader live, Pos seenLog) {
        if (!isLogMaterial(live.type(seenLog.x(), seenLog.y(), seenLog.z()))) {
            return false;
        }
        Pos trunkFoot = lowestLogTrunk(live, seenLog);
        return acceptableGroundedTrunk(live, trunkFoot, seenLog);
    }

    /** Same as {@link #acceptableLogGatherCandidate(BlockReader, Pos)} with trunk foot from {@link Gatherer}. */
    public static boolean acceptableLogGatherCandidate(BlockReader live, Pos seenLog, Pos trunkFoot) {
        if (!isLogMaterial(live.type(seenLog.x(), seenLog.y(), seenLog.z()))) {
            return false;
        }
        return acceptableGroundedTrunk(live, trunkFoot, seenLog);
    }

    static boolean acceptableGroundedTrunk(BlockReader live, Pos trunkFoot, Pos seenLog) {
        if (!isLogMaterial(live.type(trunkFoot.x(), trunkFoot.y(), trunkFoot.z()))) {
            return false;
        }
        if (!trunkTouchesNaturalGround(live, trunkFoot)) {
            return false;
        }
        return !foliageOnTrunkColumn(live, trunkFoot, seenLog);
    }

    /** In-place chop: trunk band from bot feet, grounded trunk, and mining reach. */
    public static boolean mineableTrunkLogFromFeet(BlockReader live, Pos feet, Pos log) {
        if (!withinTrunkHeightBand(feet, log)) {
            return false;
        }
        if (!acceptableLogGatherCandidate(live, log)) {
            return false;
        }
        return GatherReach.canMineFromFeet(live, feet, log);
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

    static boolean trunkTouchesNaturalGround(BlockReader live, Pos trunkFoot) {
        Material below = live.type(trunkFoot.x(), trunkFoot.y() - 1, trunkFoot.z());
        if (isAirMaterial(below) || isLogMaterial(below) || foliageBlock(below)) {
            return false;
        }
        try {
            return Blocks.ground(below);
        } catch (Throwable registryMissing) {
            return solidWithoutRegistry(below);
        }
    }

    static boolean foliageOnTrunkColumn(BlockReader live, Pos trunkFoot, Pos seenLog) {
        int top = Math.max(trunkFoot.y(), seenLog.y());
        for (int y = trunkFoot.y(); y <= top; y++) {
            if (foliageBlock(live.type(trunkFoot.x(), y, trunkFoot.z()))) {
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