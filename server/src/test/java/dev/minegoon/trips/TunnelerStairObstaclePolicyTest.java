package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TunnelerStairObstaclePolicyTest {

    @Test
    void recoveryRunsAfterFourCardinalHeadingsFail() {
        assertFalse(TunnelerStairObstaclePolicy.recoverAfterFullCardinalCycle(3));
        assertTrue(TunnelerStairObstaclePolicy.recoverAfterFullCardinalCycle(4));
    }

    @Test
    void digDownRecoveryOnlyWhenDescending() {
        assertTrue(TunnelerStairObstaclePolicy.tryDigDownOnRecovery(-1));
        assertFalse(TunnelerStairObstaclePolicy.tryDigDownOnRecovery(1));
    }
}