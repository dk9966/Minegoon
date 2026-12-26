package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.path.PillarPolicy;
import org.junit.jupiter.api.Test;

class PillarAvoidPolicyTest {

    @Test
    void singleMissWithBlocksDoesNotLockAvoid() {
        assertFalse(PillarAvoidPolicy.lockAfterControlledMiss(1, PillarPolicy.MIN_PLACE_BLOCKS));
    }

    @Test
    void repeatedMissesWithBlocksEventuallyLockAvoid() {
        assertTrue(PillarAvoidPolicy.lockAfterControlledMiss(PillarAvoidPolicy.CONTROLLED_MISS_LIMIT,
            PillarPolicy.MIN_PLACE_BLOCKS));
    }

    @Test
    void noBlocksLockAvoidImmediately() {
        assertTrue(PillarAvoidPolicy.lockAfterControlledMiss(1, PillarPolicy.MIN_PLACE_BLOCKS - 1));
    }
}