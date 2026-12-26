package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LogGatherStuckPolicyTest {

    @Test
    void thirdSameSpotSkipWithoutProgressTriggersRelocate() {
        LogGatherStuckPolicy.Tracker tracker = new LogGatherStuckPolicy.Tracker();
        tracker.onProgress(0);
        Pos stuck = new Pos(-28, 72, -48);
        AtomicInteger relocations = new AtomicInteger();
        Runnable relocate = relocations::incrementAndGet;

        assertFalse(tracker.onSkip(stuck, 0, relocate));
        assertFalse(tracker.onSkip(stuck, 0, relocate));
        assertTrue(tracker.onSkip(stuck, 0, relocate));
        assertEquals(1, relocations.get());
    }

    @Test
    void inventoryProgressResetsStreak() {
        LogGatherStuckPolicy.Tracker tracker = new LogGatherStuckPolicy.Tracker();
        tracker.onProgress(0);
        Pos stuck = new Pos(-28, 72, -48);
        AtomicInteger relocations = new AtomicInteger();

        tracker.onSkip(stuck, 0, relocations::incrementAndGet);
        tracker.onSkip(stuck, 0, relocations::incrementAndGet);
        tracker.onProgress(1);
        assertFalse(tracker.onSkip(stuck, 1, relocations::incrementAndGet));
        assertEquals(0, relocations.get());
    }

    @Test
    void differentSpotStartsNewStreak() {
        assertFalse(LogGatherStuckPolicy.forceProspectAfterSkips(2, false));
        assertTrue(LogGatherStuckPolicy.forceProspectAfterSkips(3, false));
        assertFalse(LogGatherStuckPolicy.forceProspectAfterSkips(3, true));
    }
}