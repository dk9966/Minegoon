package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void recoveryCapStopsAfterThreeSidestepsWithoutLoweringY() {
        int recoveries = 0;
        for (int i = 0; i < TunnelerStairObstaclePolicy.MAX_RECOVERIES_WITHOUT_Y_PROGRESS; i++) {
            assertFalse(TunnelerStairObstaclePolicy.recoveryCapExceeded(recoveries));
            recoveries = TunnelerStairObstaclePolicy.nextRecoveriesWithoutYProgress(recoveries, -1, 22, 22);
        }
        assertTrue(TunnelerStairObstaclePolicy.recoveryCapExceeded(recoveries));
    }

    @Test
    void loweringYResetsRecoveryCount() {
        int stuck = TunnelerStairObstaclePolicy.nextRecoveriesWithoutYProgress(2, -1, 22, 22);
        assertEquals(3, stuck);
        assertEquals(0, TunnelerStairObstaclePolicy.nextRecoveriesWithoutYProgress(stuck, -1, 22, 21));
    }

    @Test
    void sidestepStrideLimitedToNeighbourSteps() {
        assertEquals(2, TunnelerStairObstaclePolicy.MAX_SIDESTEP_STRIDE);
    }
}