package dev.minegoon.trips;

import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Step;
import dev.minegoon.world.Pos;

/** Expected pickaxe blocks mined per stair step down (matches path {@link Step#clears()}). */
public final class StairMiningPolicy {

    public static final int BLOCKS_PER_DESCEND_STEP = 3;

    private StairMiningPolicy() {
    }

    public static int descendStepClearCount() {
        Pos from = new Pos(0, 10, 0);
        Pos to = from.offset(0, -1, 0);
        return new Step(Move.DESCEND, from, to, 1, false).clears().size();
    }
}