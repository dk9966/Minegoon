package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.world.Pos;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class WalkProgressGuardTest {

    @Test
    void steadyApproachSurvivesPastThirtySeconds() {
        AtomicLong clock = new AtomicLong(0);
        Pos target = new Pos(80, 10, 24);
        Pos start = new Pos(0, 70, 0);
        WalkProgressGuard guard = new WalkProgressGuard(start, target, WalkBudget.PROSPECT_HARD_CAP_MS,
            WalkBudget.POCKET_STALL_MS, clock::get);
        for (int step = 1; step <= 75; step++) {
            clock.addAndGet(1_000);
            Pos feet = new Pos(step, 70 - step / 2, step / 3);
            assertDoesNotThrow(() -> guard.check(feet, target));
        }
    }

    @Test
    void pacingInPlaceStallsWithoutWaitingForHardCap() {
        AtomicLong clock = new AtomicLong(0);
        Pos target = new Pos(10, 10, 10);
        Pos feet = new Pos(0, 64, 0);
        WalkProgressGuard guard = new WalkProgressGuard(feet, target, WalkBudget.PROSPECT_HARD_CAP_MS,
            WalkBudget.POCKET_STALL_MS, clock::get);
        guard.check(feet, target);
        clock.addAndGet(WalkBudget.POCKET_STALL_MS);
        assertThrows(WalkBudget.WalkStall.class, () -> guard.check(feet, target));
    }
}