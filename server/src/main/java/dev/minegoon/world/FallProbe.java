package dev.minegoon.world;

import org.bukkit.Material;

/** How far air continues below a cell before ground or a solid stop. */
public final class FallProbe {

    private FallProbe() {
    }

    public static int openFallBelow(BlockReader live, int x, int y, int z) {
        int drop = 0;
        for (int dy = 1; dy <= 12; dy++) {
            Material below = live.type(x, y - dy, z);
            if (Blocks.ground(below) || Blocks.water(below)) {
                break;
            }
            if (!Blocks.passable(below)) {
                break;
            }
            drop++;
        }
        return drop;
    }
}