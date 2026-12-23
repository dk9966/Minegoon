package dev.minegoon.world;

import org.bukkit.Material;
import org.bukkit.World;

/** Detects void exposure when pillaring in the End. */
public final class VoidEdge {

    private static final int VOID_SCAN = 8;

    private VoidEdge() {
    }

    /**
     * True when {@code feet} is on End island stone with a horizontal neighbour whose
     * column has no solid ground within {@link #VOID_SCAN} blocks below.
     */
    public static boolean exposed(BlockReader live, World world, Pos feet) {
        if (world.getEnvironment() != World.Environment.THE_END) {
            return false;
        }
        if (!hasSolidBelow(live, feet, 2)) {
            return true;
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Pos beside = feet.offset(d[0], 0, d[1]);
            if (!hasSolidBelow(live, beside, VOID_SCAN)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSolidBelow(BlockReader live, Pos column, int depth) {
        for (int drop = 1; drop <= depth; drop++) {
            Material under = live.type(column.x(), column.y() - drop, column.z());
            if (!Blocks.passable(under) && !Blocks.water(under)) {
                return true;
            }
        }
        return false;
    }
}