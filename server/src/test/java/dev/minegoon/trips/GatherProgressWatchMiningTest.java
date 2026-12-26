package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class GatherProgressWatchMiningTest {

    @Test
    void noteActiveMiningResetsStallTimer() throws InterruptedException {
        GatherProgressWatch watch = new GatherProgressWatch("tester", 2);
        watch.beginTarget(new dev.minegoon.world.Pos(0, 64, 0), 2);
        Thread.sleep(25);
        watch.noteActiveMining();
        assertFalse(GatherTargetPolicy.stalledSince(watch.lastProgressMs(), System.currentTimeMillis()));
    }
}