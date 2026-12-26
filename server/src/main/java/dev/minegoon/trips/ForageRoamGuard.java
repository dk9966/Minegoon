package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
/** Detects animal search loops that stop moving on one shore patch. */
public final class ForageRoamGuard {

    /** Ignore sub-block pathing jitter when deciding the roam is stuck. */
    private static final int MEANINGFUL_MOVE_SQ = 4 * 4;

    private Pos last;
    private long stillSinceMs = System.currentTimeMillis();

    public void note(Pos feet) {
        noteAt(feet, System.currentTimeMillis());
    }

    void noteAt(Pos feet, long nowMs) {
        if (last == null || horizontalMoveSq(last, feet) >= MEANINGFUL_MOVE_SQ) {
            last = feet;
            stillSinceMs = nowMs;
        }
    }

    private static int horizontalMoveSq(Pos from, Pos to) {
        int dx = to.x() - from.x();
        int dz = to.z() - from.z();
        return dx * dx + dz * dz;
    }

    public boolean stalled(long nowMs, long maxStillMs) {
        return last != null && nowMs - stillSinceMs >= maxStillMs;
    }

    /** After a failed break-out walk, wait another full stall window before retrying. */
    public void resetStallClock(long nowMs) {
        stillSinceMs = nowMs;
    }

    /**
     * Walk onto dry land when a roam search has not moved for too long.
     * {@code dryHeadings} must be computed on the server thread (see {@link #dryLandHeadings}).
     */
    public static boolean breakShoreStalemate(Pos feet, List<int[]> dryHeadings, dev.minegoon.actions.Mover mover,
                                            dev.minegoon.actions.Checkpoint checkpoint) {
        for (int[] dir : dryHeadings) {
            if (mover.walk(Goal.away(feet, dir[0], dir[1], 28), checkpoint)) {
                return true;
            }
        }
        int sx = feet.x() >= 0 ? 1 : -1;
        return mover.walk(Goal.away(feet, sx, 0, 28), checkpoint)
            || mover.walk(Goal.away(feet, 0, 1, 28), checkpoint);
    }

    /** Cardinal directions that stay on walkable ground instead of water. */
    static List<int[]> dryLandHeadings(BlockReader world, Pos feet) {
        List<int[]> ranked = new ArrayList<>();
        int[][] cardinals = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] dir : cardinals) {
            if (dryHeading(world, feet, dir[0], dir[1])) {
                ranked.add(dir);
            }
        }
        if (ranked.isEmpty()) {
            for (int[] dir : cardinals) {
                ranked.add(dir);
            }
        }
        return ranked;
    }

    private static boolean dryHeading(BlockReader world, Pos feet, int dx, int dz) {
        int dry = 0;
        for (int step = 1; step <= 6; step++) {
            Pos ahead = feet.offset(dx * step, 0, dz * step);
            Material under = world.type(ahead.x(), ahead.y() - 1, ahead.z());
            Material at = world.type(ahead.x(), ahead.y(), ahead.z());
            if (Blocks.water(at) || Blocks.water(under)) {
                continue;
            }
            if (walkableSurface(under) && Blocks.passable(at)) {
                dry++;
            }
        }
        return dry >= 3;
    }

    private static boolean walkableSurface(Material under) {
        if (under == null || under.isAir()) {
            return false;
        }
        if (Blocks.water(under)) {
            return false;
        }
        return under == Material.GRASS_BLOCK || under == Material.DIRT || under == Material.COARSE_DIRT
            || under == Material.ROOTED_DIRT || under == Material.PODZOL || under == Material.MYCELIUM
            || under == Material.SAND || under == Material.RED_SAND || under == Material.SNOW_BLOCK
            || under == Material.STONE || under == Material.COBBLESTONE;
    }
}