package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import java.util.Set;
import org.bukkit.Material;

/** Mines a short horizontal 1×2 pocket into exposed surface stone for bulk cobble. */
public final class SurfaceStonePocket {

    public static final int DEFAULT_LENGTH = 12;

    private SurfaceStonePocket() {
    }

    public static int pocketLength(int gatherTarget) {
        return gatherTarget >= ShallowCobbleGatherFallback.bootstrapCobbleCount() + 9 ? 32 : DEFAULT_LENGTH;
    }

    /** Compass step into adjacent minable stone, or null if none. */
    public static int[] tunnelHeading(BlockReader live, Pos feet, Set<Material> minable) {
        int bestScore = Integer.MIN_VALUE;
        int[] best = null;
        for (int[] dir : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Pos face = feet.offset(dir[0], 0, dir[1]);
            if (!columnHasMinable(live, face, minable)) {
                continue;
            }
            int score = columnDepth(live, face, dir, minable);
            if (score > bestScore) {
                bestScore = score;
                best = dir;
            }
        }
        return best;
    }

    /** Cells to mine on the next forward slice: feet row and head row at {@code front}. */
    public static java.util.List<Pos> forwardFaces(BlockReader live, Pos feet, int dirX, int dirZ,
                                                  Set<Material> minable) {
        Pos front = feet.offset(dirX, 0, dirZ);
        java.util.List<Pos> cells = new java.util.ArrayList<>();
        for (int dy = 0; dy <= 1; dy++) {
            Pos cell = front.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (minable.contains(type) && (Digging.stoneExposedAt(live, cell.x(), cell.y(), cell.z())
                || Digging.cobbleExposedAt(live, cell.x(), cell.y(), cell.z()))) {
                cells.add(cell);
            }
        }
        return cells;
    }

    private static boolean columnHasMinable(BlockReader live, Pos base, Set<Material> minable) {
        for (int dy = 0; dy <= 1; dy++) {
            Material type = live.type(base.x(), base.y() + dy, base.z());
            if (minable.contains(type) && Digging.isStoneGatherBlock(type)) {
                return true;
            }
        }
        return false;
    }

    private static int columnDepth(BlockReader live, Pos start, int[] dir, Set<Material> minable) {
        int depth = 0;
        for (int step = 0; step < 16; step++) {
            Pos at = start.offset(dir[0] * step, 0, dir[1] * step);
            if (!columnHasMinable(live, at, minable)) {
                break;
            }
            depth++;
        }
        return depth;
    }
}