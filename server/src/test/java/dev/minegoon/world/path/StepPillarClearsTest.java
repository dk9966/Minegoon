package dev.minegoon.world.path;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class StepPillarClearsTest {

    @Test
    void pillarClearsHeadAndBodyBeforeJump() {
        Pos from = new Pos(-41, 56, -53);
        Pos to = from.offset(0, 1, 0);
        Step step = new Step(Move.PILLAR, from, to, 10, true);
        assertEquals(from.offset(0, 2, 0), step.clears().get(0));
        assertEquals(from.offset(0, 1, 0), step.clears().get(1));
    }
}