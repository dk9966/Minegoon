package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Vanilla destroy rates without a booted server (same constants as {@link Digging#ticks}).
 */
class MiningProgressFormulaTest {

    private static final float TICKS_PER_BREAK = 30f;

    @Test
    void stonePickOnStoneIsAboutTwelveTicks() {
        float stoneHardness = 1.5f;
        float stonePickSpeed = 4f;
        float perTick = stonePickSpeed / stoneHardness / TICKS_PER_BREAK;
        assertEquals(12, expectedTicks(perTick));
    }

    @Test
    void bareHandOnOakLogIsSixtyTicks() {
        float logHardness = 2f;
        float handSpeed = 1f;
        float perTick = handSpeed / logHardness / TICKS_PER_BREAK;
        assertEquals(60, expectedTicks(perTick));
    }

    private static long expectedTicks(float perTick) {
        return (long) Math.ceil(1 / perTick);
    }
}