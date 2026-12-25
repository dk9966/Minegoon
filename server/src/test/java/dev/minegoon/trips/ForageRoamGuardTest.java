package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class ForageRoamGuardTest {

    @Test
    void stalledWhenFeetUnchanged() {
        ForageRoamGuard guard = new ForageRoamGuard();
        guard.noteAt(new Pos(1, 64, 2), 0);
        assertFalse(guard.stalled(10_000, 25_000));
        assertTrue(guard.stalled(30_000, 25_000));
    }

    @Test
    void noteResetsStallClockOnMove() {
        ForageRoamGuard guard = new ForageRoamGuard();
        guard.noteAt(new Pos(1, 64, 2), 0);
        guard.noteAt(new Pos(2, 64, 2), 20_000);
        assertFalse(guard.stalled(40_000, 25_000));
    }
}