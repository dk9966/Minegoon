package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PathExecutorPillarSlackTest {

    @Test
    void pillarStepHasTwentyEightTickSlack() {
        assertEquals(28, PathExecutor.PILLAR_STEP_SLACK);
    }
}