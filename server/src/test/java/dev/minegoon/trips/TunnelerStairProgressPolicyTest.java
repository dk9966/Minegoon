package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TunnelerStairProgressPolicyTest {

    @Test
    void descentSucceedsOnlyWhenEndYBelowStart() {
        assertTrue(TunnelerStairProgressPolicy.madeDescentProgress(57, 54));
        assertFalse(TunnelerStairProgressPolicy.madeDescentProgress(57, 57));
        assertFalse(TunnelerStairProgressPolicy.madeDescentProgress(54, 62));
    }

    @Test
    void ascentSucceedsOnlyWhenEndYAboveStart() {
        assertTrue(TunnelerStairProgressPolicy.madeAscentProgress(40, 44));
        assertFalse(TunnelerStairProgressPolicy.madeAscentProgress(44, 40));
    }
}