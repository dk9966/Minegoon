package dev.minegoon.world;

import org.bukkit.Material;

/** Whether standing or stepping at a cell would walk off a steep drop. */
public final class LedgeGuard {

    private static final int SAFE_FALL = 3;

    private LedgeGuard() {
    }

    public static boolean steepDrop(BlockReader live, Pos feet) {
        int x = feet.x();
        int z = feet.z();
        int y = feet.y();
        if (!Blocks.passable(live.type(x, y, z))) {
            return false;
        }
        int drop = 0;
        for (int dy = 1; dy <= 6; dy++) {
            Material below = live.type(x, y - dy, z);
            if (!Blocks.passable(below) && !Blocks.water(below)) {
                break;
            }
            drop++;
        }
        return drop >= SAFE_FALL;
    }
}