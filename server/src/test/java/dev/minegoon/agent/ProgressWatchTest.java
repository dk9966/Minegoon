package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class ProgressWatchTest {

    @Test
    void detectsStandingStill() {
        ProgressWatch watch = new ProgressWatch();
        long start = 0;
        watch.sample(new Pos(0, 64, 0), start);
        watch.sample(new Pos(0, 64, 0), start + ProgressWatch.STAND_STILL_MS - 1);
        assertFalse(watch.stoodStill(start + ProgressWatch.STAND_STILL_MS - 1));
        watch.sample(new Pos(0, 64, 0), start + ProgressWatch.STAND_STILL_MS + 1);
        assertTrue(watch.stoodStill(start + ProgressWatch.STAND_STILL_MS + 1));
    }

    @Test
    void detectsPingPongLoop() {
        ProgressWatch watch = new ProgressWatch();
        long t = 0;
        Pos a = new Pos(0, 64, 0);
        Pos b = new Pos(5, 64, 0);
        for (int i = 0; i < ProgressWatch.LOOP_SAMPLES; i++) {
            watch.sample(i % 2 == 0 ? a : b, t++);
        }
        assertTrue(watch.looping());
    }
}