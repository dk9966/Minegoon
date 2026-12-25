package dev.minegoon.world;

import dev.minegoon.actions.Digging;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.Tag;

/** Head space before jump-placing a pillar block (path and vertical ascent). */
public final class PillarHeadroom {

    private PillarHeadroom() {
    }

    /** Blocks to mine high-first before a pillar at {@code pillarFoot} (standing cell). */
    public static List<Pos> cellsToClear(BlockReader live, Pos pillarFoot) {
        List<Pos> ordered = new ArrayList<>();
        for (int dy = 2; dy >= 1; dy--) {
            Pos cell = pillarFoot.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (Blocks.passable(type) && !clingingVine(type)) {
                continue;
            }
            Pos above = cell.offset(0, 1, 0);
            Material falling = live.type(above.x(), above.y(), above.z());
            if (falling == Material.GRAVEL || falling == Material.SAND) {
                if (!ordered.contains(above)) {
                    ordered.add(above);
                }
            }
            if (!safeToBreak(live, cell)) {
                continue;
            }
            if (!ordered.contains(cell)) {
                ordered.add(cell);
            }
        }
        return ordered;
    }

    /** Null when pillar placement is safe after {@link #cellsToClear} is mined. */
    public static String blockReason(BlockReader live, Pos pillarFoot) {
        for (int dy = 2; dy >= 1; dy--) {
            Pos cell = pillarFoot.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (Blocks.passable(type) && !clingingVine(type)) {
                continue;
            }
            if (Digging.lavaBeside(live, cell.x(), cell.y(), cell.z())) {
                return "lava beside headroom";
            }
            Material above = live.type(cell.x(), cell.y() + 1, cell.z());
            if (above == Material.GRAVEL) {
                return "gravel above headroom";
            }
            if (above == Material.SAND) {
                return "sand above headroom";
            }
            if (!safeToBreak(live, cell)) {
                return "unsafe headroom";
            }
        }
        return null;
    }

    public static boolean canPlaceAfterClear(BlockReader live, Pos pillarFoot) {
        for (int dy = 1; dy <= 2; dy++) {
            Material type = live.type(pillarFoot.x(), pillarFoot.y() + dy, pillarFoot.z());
            if (!Blocks.passable(type) && !clingingVine(type)) {
                return false;
            }
        }
        return true;
    }

    private static boolean safeToBreak(BlockReader live, Pos cell) {
        Material type = live.type(cell.x(), cell.y(), cell.z());
        if (type == Material.BEDROCK || type == Material.BARRIER) {
            return false;
        }
        return !Digging.lavaBeside(live, cell.x(), cell.y(), cell.z());
    }

    private static boolean clingingVine(Material type) {
        return Tag.CLIMBABLE.isTagged(type) && Tag.REPLACEABLE.isTagged(type);
    }
}