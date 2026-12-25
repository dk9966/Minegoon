package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import dev.minegoon.world.Pos;
import org.bukkit.Material;

/** Surface iron runs should descend toward the y=16 band instead of pacing on mid-level caves. */
public final class IronOreProspectPolicy {

    public static final int SURFACE_BAND_LOW = 50;
    public static final int SURFACE_BAND_HIGH = 75;
    public static final int IRON_PEAK_HIGH = 32;
    /** Above this feet y, iron search should descend — not roam horizontally at y ~62. */
    public static final int HIGH_BAND_DESCEND_Y = 45;
    public static final int SHORT_STAIR_LEG = 8;
    /** Mined stair target band for iron search when still on the surface band. */
    public static final int HIGH_BAND_STAIR_FLOOR = 28;
    public static final int HIGH_BAND_STAIR_STALL_LIMIT = 4;
    /** Shallow iron never walks to cave targets above this y or above current feet. */
    public static final int SHALLOW_IRON_CAVE_MAX_Y = 40;
    public static final int SHALLOW_IRON_MINE_FLOOR = 22;

    private IronOreProspectPolicy() {
    }

    public static boolean stillAboveIronSearchBand(int feetY) {
        return feetY > SHALLOW_IRON_MINE_FLOOR;
    }

    public static boolean allowShallowIronCaveTarget(Pos feet, Pos target) {
        int targetY = target.y();
        if (targetY > SHALLOW_IRON_CAVE_MAX_Y) {
            return false;
        }
        return targetY <= feet.y();
    }

    public static int shallowIronMineFloor(int feetY) {
        if (feetY <= SHALLOW_IRON_MINE_FLOOR) {
            return feetY;
        }
        return SHALLOW_IRON_MINE_FLOOR;
    }

    public static int shallowIronMineSteps(int feetY) {
        int floor = shallowIronMineFloor(feetY);
        if (feetY <= floor) {
            return 0;
        }
        return Math.min(DepthDescentPolicy.STAIR_LEG, feetY - floor);
    }

    /** Feet y to reach with one mined stair leg from high surface feet. */
    public static int highBandStairFloor(int feetY) {
        if (feetY <= HIGH_BAND_STAIR_FLOOR) {
            return feetY;
        }
        return HIGH_BAND_STAIR_FLOOR;
    }

    public static int highBandStairSteps(int feetY) {
        int floor = highBandStairFloor(feetY);
        if (feetY <= floor) {
            return 0;
        }
        return Math.min(DepthDescentPolicy.STAIR_LEG, feetY - floor);
    }

    public static boolean shallowIronGather(Step.Gather gather) {
        if (gather.item().contains(Material.RAW_IRON)) {
            return true;
        }
        return gather.blocks().contains(Material.IRON_ORE) || gather.blocks().contains(Material.DEEPSLATE_IRON_ORE);
    }

    /**
     * While still high on the surface band, only walk to cave floors that drop
     * toward iron height or are already in the peak band.
     */
    public static boolean allowCaveTarget(Pos feet, Pos target) {
        int feetY = feet.y();
        if (feetY >= HIGH_BAND_DESCEND_Y) {
            return target.y() <= IRON_PEAK_HIGH + 8;
        }
        if (feetY < SURFACE_BAND_LOW || feetY > SURFACE_BAND_HIGH) {
            return true;
        }
        int targetY = target.y();
        if (targetY <= IRON_PEAK_HIGH) {
            return true;
        }
        return targetY <= feetY - 4;
    }

    public static boolean highBandDescendFeet(int feetY) {
        return feetY >= HIGH_BAND_DESCEND_Y;
    }
}