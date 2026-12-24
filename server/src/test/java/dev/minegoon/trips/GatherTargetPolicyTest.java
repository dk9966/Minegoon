package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GatherTargetPolicyTest {

    @Test
    void givesUpAfterRepeatedFailures() {
        assertFalse(GatherTargetPolicy.exhaustedTargetAttempts(2));
        assertTrue(GatherTargetPolicy.exhaustedTargetAttempts(3));
    }

    @Test
    void detectsTwentySecondStall() {
        long now = 100_000;
        assertFalse(GatherTargetPolicy.stalledSince(now - 19_000, now));
        assertTrue(GatherTargetPolicy.stalledSince(now - 20_000, now));
    }

    @Test
    void abandonsAfterThreeNonProductiveDigs() {
        assertFalse(GatherTargetPolicy.tooManyNonProductiveDigs(2));
        assertTrue(GatherTargetPolicy.tooManyNonProductiveDigs(3));
    }
}