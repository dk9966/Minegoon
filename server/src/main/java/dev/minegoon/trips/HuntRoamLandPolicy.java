package dev.minegoon.trips;

import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import dev.minegoon.world.WorldView;
import org.bukkit.Material;

/** Prefer dry land when roaming to hunt animals. */
public final class HuntRoamLandPolicy {

    private static final int SHORE_WATER_SCAN = 6;

    private HuntRoamLandPolicy() {
    }

    public static boolean dryLandPatch(WorldView view, Pos at) {
        if (!view.covers(at.x(), at.z())) {
            return false;
        }
        int surface = view.highest(at.x(), at.z());
        if (view.type(at.x(), surface, at.z()) == Material.WATER) {
            return false;
        }
        Material under = view.type(at.x(), at.y() - 1, at.z());
        if (Blocks.water(under) || under == Material.WATER) {
            return false;
        }
        if (!Blocks.ground(under) && at.y() > surface + 2) {
            return false;
        }
        return !shoreWaterNear(view, at);
    }

    private static boolean shoreWaterNear(WorldView view, Pos at) {
        for (int[] d : new int[][] {{0, 0}, {SHORE_WATER_SCAN, 0}, {-SHORE_WATER_SCAN, 0}, {0, SHORE_WATER_SCAN},
            {0, -SHORE_WATER_SCAN}}) {
            int x = at.x() + d[0];
            int z = at.z() + d[1];
            if (!view.covers(x, z)) {
                continue;
            }
            int high = view.highest(x, z);
            if (view.type(x, high, z) == Material.WATER) {
                return true;
            }
        }
        return false;
    }
}