package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class WalkBudgetTest {

    @Test
    void pacingInPlaceEventuallyStalls() {
        Pos center = new Pos(0, 64, 0);
        Checkpoint bounded = WalkBudget.guarding(() -> {
        }, center, () -> center, WalkBudget.POCKET_STALL_MS);
        bounded.check();
        try {
            Thread.sleep(WalkBudget.POCKET_STALL_MS + 50);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        assertThrows(WalkBudget.WalkStall.class, bounded::check);
    }
}