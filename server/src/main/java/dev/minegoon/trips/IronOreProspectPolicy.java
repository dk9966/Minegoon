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

    private IronOreProspectPolicy() {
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