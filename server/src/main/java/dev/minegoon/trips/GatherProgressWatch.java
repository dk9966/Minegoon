package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/** Tracks gather inventory progress and per-block failures; aborts long stalls. */
final class GatherProgressWatch {

    private static final Logger LOG = Logger.getLogger("Minegoon");

    private final String who;
    private int lastItemCount;
    private long lastProgressMs = System.currentTimeMillis();
    private long lastStallLogMs;
    private boolean prospectAfterStall;
    private final Map<Pos, Integer> failures = new HashMap<>();
    private Pos activeTarget;

    GatherProgressWatch(String who, int initialCount) {
        this.who = who;
        this.lastItemCount = initialCount;
    }

    void noteItemCount(int count) {
        if (count > lastItemCount) {
            lastItemCount = count;
            lastProgressMs = System.currentTimeMillis();
        }
    }

    void beginTarget(Pos target) {
        activeTarget = target;
    }

    int recordTargetFailure(Pos target) {
        Pos key = target;
        return failures.merge(key, 1, Integer::sum);
    }

    void checkpoint(int itemCount) {
        checkpoint(itemCount, false, false);
    }

    void checkpoint(int itemCount, boolean abortWalkOnStall, boolean mayArmProspectAfterStall) {
        noteItemCount(itemCount);
        long now = System.currentTimeMillis();
        if (!GatherTargetPolicy.stalledSince(lastProgressMs, now)) {
            return;
        }
        if (now - lastStallLogMs >= GatherTargetPolicy.STALL_WITHOUT_PROGRESS_MS) {
            LOG.info(who + " gather stalled " + ((now - lastProgressMs) / 1000) + "s without "
                + "inventory progress at " + activeTarget);
            lastStallLogMs = now;
        }
        if (abortWalkOnStall) {
            lastProgressMs = now;
            throw new GatherStall(activeTarget);
        }
        if (mayArmProspectAfterStall) {
            prospectAfterStall = true;
        }
    }

    /** After moving to a new search spot, look for nearby blocks before roaming again. */
    void resetAfterProspect(int itemCount) {
        lastItemCount = itemCount;
        lastProgressMs = System.currentTimeMillis();
        lastStallLogMs = 0;
        prospectAfterStall = false;
        activeTarget = null;
    }

    boolean consumeProspectAfterStall() {
        if (!prospectAfterStall) {
            return false;
        }
        prospectAfterStall = false;
        return true;
    }

    /** Thrown from a walk checkpoint so a long route attempt yields back to the gather loop. */
    static final class GatherStall extends ActionFailed {
        private final Pos target;

        GatherStall(Pos target) {
            super("gather stalled without progress");
            this.target = target;
        }

        Pos target() {
            return target;
        }
    }
}