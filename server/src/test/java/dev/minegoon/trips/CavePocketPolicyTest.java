package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class CavePocketPolicyTest {

    @Test
    void detectsPacingInSmallRadius() {
        Pos center = new Pos(0, 10, 0);
        assertTrue(CavePocketPolicy.inSamePocket(center, new Pos(3, 11, 2)));
        assertFalse(CavePocketPolicy.inSamePocket(center, new Pos(12, 10, 0)));
    }

    @Test
    void exhaustsAfterRepeatedMoves() {
        assertFalse(CavePocketPolicy.exhausted(3));
        assertTrue(CavePocketPolicy.exhausted(4));
    }
}