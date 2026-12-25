package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;

/** Quick 2-down entry and 1×2 horizontal crawl for bulk cobble orders. Main-thread planning only. */
public final class BulkCobbleEntryTunnel {

    public static final int BULK_TARGET = 12;
    public static final int DEFAULT_SLICES = 16;

    private BulkCobbleEntryTunnel() {
    }

    public static boolean applies(int gatherTarget, Set<Material> blocks) {
        return gatherTarget >= BULK_TARGET && Digging.wantsShallowCobbleGather(blocks);
    }

    /** True when stone is underfoot or beside feet at the same level. */
    public static boolean stoneBesideOrUnder(BlockReader live, Pos feet, Set<Material> minable) {
        for (int dy = 1; dy <= Digging.SHALLOW_STONE_MAX_BELOW_FEET; dy++) {
            if (stoneCell(live, feet.offset(0, -dy, 0), minable)) {
                return true;
            }
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Pos side = feet.offset(d[0], 0, d[1]);
            for (int dy = 0; dy <= Digging.SHALLOW_STONE_MAX_BELOW_FEET; dy++) {
                if (stoneCell(live, side.offset(0, -dy, 0), minable)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean stoneCell(BlockReader live, Pos cell, Set<Material> minable) {
        Material type = live.type(cell.x(), cell.y(), cell.z());
        return minable.contains(type) && Digging.isStoneGatherBlock(type);
    }

    /** Compass step into minable stone, preferring horizontal tunnel. */
    public static int[] tunnelHeading(BlockReader live, Pos feet, Set<Material> minable) {
        int[] fromPocket = SurfaceStonePocket.tunnelHeading(live, feet, minable);
        if (fromPocket != null) {
            return fromPocket;
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Pos face = feet.offset(d[0], 0, d[1]);
            if (columnHasMinable(live, face, minable) || columnHasMinable(live, face.offset(0, -1, 0), minable)) {
                return d;
            }
        }
        return null;
    }

    /** Blocks to mine on the next forward slice (1×2 corridor at {@code feet}). */
    public static List<Pos> forwardSlice(BlockReader live, Pos feet, int dirX, int dirZ, Set<Material> minable) {
        List<Pos> cells = new ArrayList<>();
        Pos front = feet.offset(dirX, 0, dirZ);
        for (int dy = 0; dy <= 1; dy++) {
            Pos cell = front.offset(0, dy, 0);
            if (minableStone(live, cell, minable)) {
                cells.add(cell);
            }
        }
        Material floor = live.type(front.x(), front.y() - 1, front.z());
        if (minable.contains(floor) && Digging.isStoneGatherBlock(floor)) {
            cells.add(front.offset(0, -1, 0));
        }
        return cells;
    }

    private static boolean columnHasMinable(BlockReader live, Pos base, Set<Material> minable) {
        for (int dy = 0; dy <= 1; dy++) {
            if (minableStone(live, base.offset(0, dy, 0), minable)) {
                return true;
            }
        }
        return false;
    }

    private static boolean minableStone(BlockReader live, Pos cell, Set<Material> minable) {
        Material type = live.type(cell.x(), cell.y(), cell.z());
        if (!minable.contains(type) || !Digging.isStoneGatherBlock(type)) {
            return false;
        }
        return Blocks.passable(live.type(cell.x(), cell.y() + 1, cell.z()))
            || Digging.stoneExposedAt(live, cell.x(), cell.y(), cell.z())
            || Digging.cobbleExposedAt(live, cell.x(), cell.y(), cell.z());
    }
}