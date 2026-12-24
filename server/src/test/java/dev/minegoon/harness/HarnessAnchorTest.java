package dev.minegoon.harness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HarnessAnchorTest {

    @Test
    void usesLiveFeetWhenSetupWasHigherAfterCarve() {
        assertEquals(68, HarnessAnchor.feetYForHarness(70, 68));
    }

    @Test
    void keepsSetupWhenWithinOneBlock() {
        assertEquals(69, HarnessAnchor.feetYForHarness(68, 69));
    }

    @Test
    void keepsTripStartYWhenHelperEndedOnHigherGround() {
        assertEquals(68, HarnessAnchor.feetYForHarness(68, 72));
    }
}