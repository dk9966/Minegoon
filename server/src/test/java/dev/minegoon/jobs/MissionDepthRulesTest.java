package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.jobs.Mission.Check;
import java.util.List;
import org.junit.jupiter.api.Test;

class MissionDepthRulesTest {

    @Test
    void depthOnlyWhenDoneWhenIsYAtMost() {
        assertTrue(MissionDepthRules.depthOnly(new Mission.Plan(List.of(), List.of(Check.yAtMost(-54)))));
    }

    @Test
    void notDepthOnlyWhenHaveItems() {
        assertFalse(MissionDepthRules.depthOnly(
            new Mission.Plan(List.of(), List.of(Check.have("diamond", 3)))));
    }
}