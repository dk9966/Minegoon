package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.MiningReach;
import dev.minegoon.world.Pos;

/** When a gather step can mine without walking first. */
public final class GatherReach {

    private GatherReach() {
    }

    public static boolean canMineFromFeet(BlockReader world, Pos feet, Pos block) {
        return MiningReach.canMine(world, feet, block);
    }
}