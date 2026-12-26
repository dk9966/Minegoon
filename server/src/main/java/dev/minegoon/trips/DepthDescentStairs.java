package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.FallProbe;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;

/** Picks a safe compass heading before mining a stair leg downward. Main-thread only. */
public final class DepthDescentStairs {

    private static final int[][] CARDINALS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int MAX_SHEER_DROP = DepthDescentPolicy.MAX_CAVE_WALK_DROP;

    private DepthDescentStairs() {
    }

    /** Headings safe to start {@link Tunneler#down}, nearest-first unchanged order. */
    public static List<int[]> safeHeadings(BlockReader live, Pos feet) {
        List<int[]> safe = new ArrayList<>();
        for (int[] heading : CARDINALS) {
            if (headingSafe(live, feet, heading[0], heading[1])) {
                safe.add(heading);
            }
        }
        return safe;
    }

    static boolean headingSafe(BlockReader live, Pos feet, int dirX, int dirZ) {
        Pos step = feet.offset(dirX, 0, dirZ);
        Material at = live.type(step.x(), step.y(), step.z());
        Material under = live.type(step.x(), step.y() - 1, step.z());
        if (Blocks.water(at) || Blocks.water(under) || at == Material.LAVA || under == Material.LAVA) {
            return false;
        }
        if (Digging.lavaBeside(live, step.x(), step.y(), step.z())) {
            return false;
        }
        int drop = FallProbe.openFallBelow(live, step.x(), step.y(), step.z());
        if (drop > MAX_SHEER_DROP && !Blocks.ground(under)) {
            return false;
        }
        return true;
    }
}