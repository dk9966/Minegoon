package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ForemanGoalTest {

    @Test
    void recoverDoesNotRetryAfterFailure() {
        assertFalse(ForemanPolicies.shouldRetryRecoverDroppedItems());
    }

    @Test
    void craftJobStuckWhileGoalMetFinishesViaGoalCheck() {
        assertTrue(ForemanPolicies.craftJobStuckWhileGoalMet(1, 2, 1, 2, 2));
        assertTrue(ForemanPolicies.goalSatisfied(2, 2));
    }

    @Test
    void craftJobNotStuckWhenPlanMatchesInventory() {
        assertFalse(ForemanPolicies.craftJobStuckWhileGoalMet(0, 2, 1, 2, 2));
    }
}