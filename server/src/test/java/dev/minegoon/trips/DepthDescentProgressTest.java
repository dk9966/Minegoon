package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthDescentProgressTest {

    @Test
    void bounceAfterDeepestDoesNotResetStallCounter() {
        DepthDescentProgress progress = new DepthDescentProgress(66);
        progress.noteCaveMove(40);
        progress.noteCaveMove(11);
        assertEquals(11, progress.bestY());
        assertEquals(0, progress.withoutProgress());

        progress.noteCaveMove(51);
        assertEquals(11, progress.bestY());
        assertEquals(1, progress.withoutProgress());

        progress.noteCaveMove(43);
        assertEquals(11, progress.bestY());
        assertEquals(2, progress.withoutProgress());
        assertTrue(progress.shouldLockMinedDescent(20));
        assertFalse(progress.shouldLockMinedDescent(50));
    }

    @Test
    void newDeepestResetsStallCounter() {
        DepthDescentProgress progress = new DepthDescentProgress(50);
        progress.noteCaveMove(48);
        progress.noteCaveMove(46);
        assertEquals(0, progress.withoutProgress());
        progress.noteCaveMove(50);
        assertEquals(1, progress.withoutProgress());
        progress.noteCaveMove(44);
        assertEquals(44, progress.bestY());
        assertEquals(0, progress.withoutProgress());
        assertFalse(progress.shouldLockMinedDescent(50));
    }
}