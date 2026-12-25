package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.world.Pos;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ControlledDescentWalkBudgetTest {

    @Test
    void prospectGuardSurvivesRepeatedCheckpointCalls() {
        Pos feet = new Pos(0, 20, 0);
        Pos target = new Pos(8, 20, 0);
        AtomicLong clock = new AtomicLong(0);
        WalkProgressGuard guard = new WalkProgressGuard(feet, target, WalkBudget.PROSPECT_HARD_CAP_MS,
            WalkBudget.POCKET_STALL_MS, clock::get);
        Checkpoint checkpoint = WalkBudget.controlledDescentProspect(Checkpoint.NONE, target, () -> feet, () -> 13, guard);
        assertDoesNotThrow(checkpoint::check);
        clock.addAndGet(WalkBudget.POCKET_STALL_MS);
        assertThrows(WalkBudget.WalkStall.class, checkpoint::check);
    }

    @Test
    void abortsWhenFeetClimbAboveDescentFloor() {
        Pos feet = new Pos(0, 50, 0);
        Pos target = new Pos(4, 50, 0);
        int descentFloorY = 13;
        WalkProgressGuard guard = WalkProgressGuard.prospect(feet, target);
        Checkpoint checkpoint = WalkBudget.controlledDescentProspect(Checkpoint.NONE, target, () -> feet,
            () -> descentFloorY, guard);
        assertThrows(WalkBudget.WalkStall.class, checkpoint::check);
    }
}