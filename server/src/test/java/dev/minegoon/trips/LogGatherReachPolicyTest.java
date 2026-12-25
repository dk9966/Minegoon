package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class LogGatherReachPolicyTest {

    @Test
    void heightBandRejectsCanopy() {
        Pos feet = new Pos(0, 64, 0);
        assertFalse(LogGatherReachPolicy.withinTrunkHeightBand(feet, new Pos(0, 70, 0)));
        assertTrue(LogGatherReachPolicy.withinTrunkHeightBand(feet, new Pos(0, 66, 0)));
    }

    @Test
    void logTargetsTimeOutFasterThanGenericGather() {
        assertTrue(LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS < 20_000);
        assertEquals(12_000, LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS);
    }
}