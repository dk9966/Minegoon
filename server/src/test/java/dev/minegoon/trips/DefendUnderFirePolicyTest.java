package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DefendUnderFirePolicyTest {

    @Test
    void closeThreatUsesSixBlockRadius() {
        assertEquals(6.0, DefendUnderFirePolicy.CLOSE_THREAT);
    }

    @Test
    void lowHealthEngageThresholdIsTwelveHearts() {
        assertEquals(12.0, DefendUnderFirePolicy.LOW_HEALTH);
    }
}