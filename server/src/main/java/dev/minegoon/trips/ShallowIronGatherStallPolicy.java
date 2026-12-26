package dev.minegoon.trips;

import dev.minegoon.jobs.Step;

/** When surface iron gather stalls while still high, force prospect descent. */
public final class ShallowIronGatherStallPolicy {

    /** Longer than {@link GatherTargetPolicy#STALL_WITHOUT_PROGRESS_MS} to avoid false trips. */
    public static final long FORCE_PROSPECT_MS = 40_000;

    private ShallowIronGatherStallPolicy() {
    }

    public static boolean shouldForceProspect(Step.Gather step, int feetY, long lastProgressMs, long nowMs) {
        if (!IronOreProspectPolicy.shallowIronGather(step)) {
            return false;
        }
        if (!IronOreProspectPolicy.stillAboveIronSearchBand(feetY)) {
            return false;
        }
        return nowMs - lastProgressMs >= FORCE_PROSPECT_MS;
    }
}