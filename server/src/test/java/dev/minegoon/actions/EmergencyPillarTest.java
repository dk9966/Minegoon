package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.path.PillarPolicy;
import org.junit.jupiter.api.Test;

class EmergencyPillarTest {

    @Test
    void refusesZeroBlocksOrAirUnderfoot() {
        assertFalse(EmergencyPillar.canAttempt(0, false, true));
        assertFalse(EmergencyPillar.canAttempt(8, false, false));
        assertFalse(EmergencyPillar.canAttempt(3, false, true));
    }

    @Test
    void allowsWhenBlocksStandableAndNotAvoiding() {
        assertTrue(EmergencyPillar.canAttempt(PillarPolicy.MIN_PLACE_BLOCKS, false, true));
        assertFalse(EmergencyPillar.canAttempt(PillarPolicy.MIN_PLACE_BLOCKS, true, true));
    }

    @Test
    void reservedBlocksReduceCountableThrowaways() {
        int all = 6;
        int withoutCobble = 2;
        assertTrue(withoutCobble < all);
        assertFalse(EmergencyPillar.canAttempt(withoutCobble, false, true));
        assertTrue(EmergencyPillar.canAttempt(all, false, true));
    }
}