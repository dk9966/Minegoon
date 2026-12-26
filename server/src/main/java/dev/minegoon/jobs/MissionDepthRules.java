package dev.minegoon.jobs;

import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.jobs.Mission.Plan;

/** When a mission is only about reaching depth, not gathering ore along the way. */
public final class MissionDepthRules {

    private MissionDepthRules() {
    }

    public static boolean depthOnly(Plan plan) {
        return plan != null && !plan.doneWhen().isEmpty()
            && plan.doneWhen().stream().allMatch(check -> check.kind() == Check.Kind.Y_AT_MOST);
    }
}