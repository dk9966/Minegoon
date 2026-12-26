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
    void subBlockJitterDoesNotResetStall() {
        ForageRoamGuard guard = new ForageRoamGuard();
        guard.noteAt(new Pos(112, 64, -109), 0);
        guard.noteAt(new Pos(113, 64, -109), 15_000);
        assertTrue(guard.stalled(30_000, 25_000));
    }

    @Test
    void meaningfulMoveResetsStall() {
        ForageRoamGuard guard = new ForageRoamGuard();
        guard.noteAt(new Pos(112, 64, -109), 0);
        guard.noteAt(new Pos(118, 64, -109), 20_000);
        assertFalse(guard.stalled(40_000, 25_000));
    }
}