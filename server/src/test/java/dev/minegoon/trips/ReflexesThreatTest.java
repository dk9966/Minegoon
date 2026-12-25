package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ReflexesThreatTest {

    @Test
    void lowHealthEatsToFullBar() {
        Vitals hurt = new Vitals(10, 20, 12, 6);
        assertEquals(Vitals.FULL, Reflexes.eatThresholdFor(hurt, false, 4));
    }

    @Test
    void caveThreatEatsToFullBar() {
        Vitals ok = new Vitals(18, 20, 16, 6);
        assertEquals(Vitals.FULL, Reflexes.eatThresholdFor(ok, true, 4));
    }
}