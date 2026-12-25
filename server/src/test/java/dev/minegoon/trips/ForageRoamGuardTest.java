package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class ForageRoamGuardTest {

    @Test
    void detectsStandingStill() {
        ForageRoamGuard guard = new ForageRoamGuard();
        long t = 1_000_000L;
        guard.noteAt(new Pos(110, 64, -111), t);
        assertFalse(guard.stalled(t + ForagePolicies.ROAM_STALL_MS - 1, ForagePolicies.ROAM_STALL_MS));
        assertTrue(guard.stalled(t + ForagePolicies.ROAM_STALL_MS, ForagePolicies.ROAM_STALL_MS));
    }

    @Test
    void movementResetsStall() {
        ForageRoamGuard guard = new ForageRoamGuard();
        long t = 1_000_000L;
        guard.noteAt(new Pos(0, 64, 0), t);
        guard.noteAt(new Pos(1, 64, 0), t + 1);
        assertFalse(guard.stalled(t + ForagePolicies.ROAM_STALL_MS, ForagePolicies.ROAM_STALL_MS));
    }

    @Test
    void failedBreakoutResetsStallClock() {
        ForageRoamGuard guard = new ForageRoamGuard();
        long t = 1_000_000L;
        guard.noteAt(new Pos(110, 64, -111), t);
        assertTrue(guard.stalled(t + ForagePolicies.ROAM_STALL_MS, ForagePolicies.ROAM_STALL_MS));
        long afterFailedWalk = t + ForagePolicies.ROAM_STALL_MS;
        guard.resetStallClock(afterFailedWalk);
        assertFalse(guard.stalled(afterFailedWalk + 1, ForagePolicies.ROAM_STALL_MS));
    }
}