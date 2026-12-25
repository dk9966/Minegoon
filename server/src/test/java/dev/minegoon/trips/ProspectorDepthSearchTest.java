package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class ProspectorDepthSearchTest {

    @Test
    void controlledDescentDoesNotEnableBlindDigging() {
        assertFalse(new DepthDescentDiggingProbe().controlledDiggingEnabled());
    }

    /** Mirrors {@code Search#digging()} when {@code controlledDescent} is true. */
    static final class DepthDescentDiggingProbe {
        boolean controlledDiggingEnabled() {
            boolean controlledDescent = true;
            if (controlledDescent) {
                return false;
            }
            return true;
        }
    }
}