package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DefendCloseQuartersPolicyTest {

    @Test
    void standsWhenArmedAndAllPursuersClose() {
        assertTrue(DefendCloseQuartersPolicy.standAndFightWhen(true, true, true));
    }

    @Test
    void doesNotStandWhenUnarmedOrFar() {
        assertFalse(DefendCloseQuartersPolicy.standAndFightWhen(false, true, true));
        assertFalse(DefendCloseQuartersPolicy.standAndFightWhen(true, false, true));
        assertFalse(DefendCloseQuartersPolicy.standAndFightWhen(true, true, false));
    }
}