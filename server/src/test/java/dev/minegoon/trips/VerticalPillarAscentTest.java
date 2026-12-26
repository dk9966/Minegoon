package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.List;
import org.junit.jupiter.api.Test;

class VerticalPillarAscentTest {

    @Test
    void breakAndPillarPlan() {
        VerticalPillarAscent.StepPlan plan = VerticalPillarAscent.StepPlan.breakAndPillar(List.of(new Pos(0, 12, 0)));
        assertTrue(plan.pillar());
        assertEquals(1, plan.breakCells().size());
        assertTrue(plan.sidesteps().isEmpty());
        assertTrue(plan.giveUpReason() == null);
    }

}