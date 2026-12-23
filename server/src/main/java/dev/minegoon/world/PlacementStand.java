package dev.minegoon.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bukkit.Material;

/** Feet positions to place a block at {@code cell} without standing inside its hitbox. */
public final class PlacementStand {

    private static final int[][] HORIZONTAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1},
        {2, 0}, {-2, 0}, {0, 2}, {0, -2}};

    private PlacementStand() {
    }

    /**
     * Best feet cell from which to place {@code material} into {@code cell}: 1–4
     * blocks away, not overlapping the target column, with solid ground and clear body room.
     */
    public static Pos best(BlockReader world, Pos feet, Pos cell) {
        List<Pos> candidates = candidates(world, feet, cell);
        return candidates.stream().min(Comparator.comparingDouble(p -> p.distanceSquared(cell))).orElse(null);
    }

    static List<Pos> candidates(BlockReader world, Pos feet, Pos cell) {
        List<Pos> spots = new ArrayList<>();
        for (int[] d : HORIZONTAL) {
            for (int dy : new int[] {0, 1, -1}) {
                Pos stand = new Pos(cell.x() + d[0], cell.y() + dy, cell.z() + d[1]);
                if (overlapsTarget(stand, cell)) {
                    continue;
                }
                if (!canStand(world, stand)) {
                    continue;
                }
                if (!reachableFace(world, stand, cell)) {
                    continue;
                }
                spots.add(stand);
            }
        }
        return spots;
    }

    private static boolean overlapsTarget(Pos stand, Pos cell) {
        return stand.x() == cell.x() && stand.z() == cell.z() && (stand.y() == cell.y() || stand.y() == cell.y() + 1);
    }

    private static boolean canStand(BlockReader world, Pos stand) {
        Material ground = world.type(stand.x(), stand.y() - 1, stand.z());
        if (!Blocks.ground(ground) && !Blocks.passable(world.type(stand.x(), stand.y(), stand.z()))) {
            return false;
        }
        if (!Blocks.passable(world.type(stand.x(), stand.y(), stand.z()))) {
            return false;
        }
        if (!Blocks.passable(world.type(stand.x(), stand.y() + 1, stand.z()))) {
            return false;
        }
        return true;
    }

    private static boolean reachableFace(BlockReader world, Pos stand, Pos cell) {
        int dx = Integer.signum(cell.x() - stand.x());
        int dz = Integer.signum(cell.z() - stand.z());
        int dy = Integer.signum(cell.y() - stand.y());
        if (dx == 0 && dz == 0 && dy == 0) {
            return false;
        }
        int sx = cell.x() - dx;
        int sy = cell.y() - dy;
        int sz = cell.z() - dz;
        return world.type(sx, sy, sz).isSolid();
    }
}