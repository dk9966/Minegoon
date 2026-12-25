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
    private final Map<Pos, Integer> failures = new HashMap<>();
    private final Map<Pos, Integer> nonProductiveDigs = new HashMap<>();
    private Pos activeTarget;
    private long targetAttemptMs;
    private int targetItemsAtStart;
    private long targetMaxAttemptMs = GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS;
    private long stallLogIntervalMs = GatherTargetPolicy.STALL_WITHOUT_PROGRESS_MS;

    GatherProgressWatch(String who, int initialCount) {
        this.who = who;
        this.lastItemCount = initialCount;
        this.targetItemsAtStart = initialCount;
    }

    long lastProgressMs() {
        return lastProgressMs;
    }

    void noteItemCount(int count) {
        if (count > lastItemCount) {
            lastItemCount = count;
            lastProgressMs = System.currentTimeMillis();
            if (count > targetItemsAtStart) {
                targetItemsAtStart = count;
                targetAttemptMs = System.currentTimeMillis();
            }
        }
    }

    /** Chopping/mining in progress without a pickup yet (trunk column, slow breaks). */
    void noteActiveMining() {
        lastProgressMs = System.currentTimeMillis();
        targetAttemptMs = System.currentTimeMillis();
    }

    void beginTarget(Pos target, int stepItemCount) {
        beginTarget(target, stepItemCount, GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS,
            GatherTargetPolicy.STALL_WITHOUT_PROGRESS_MS);
    }

    void beginTarget(Pos target, int stepItemCount, long maxAttemptMs, long stallLogMs) {
        activeTarget = target;
        targetItemsAtStart = stepItemCount;
        targetAttemptMs = System.currentTimeMillis();
        targetMaxAttemptMs = maxAttemptMs;
        stallLogIntervalMs = stallLogMs;
    }

    int recordTargetFailure(Pos target) {
        Pos key = target;
        return failures.merge(key, 1, Integer::sum);
    }

    int recordNonProductiveDig(Pos target) {
        return nonProductiveDigs.merge(target, 1, Integer::sum);
    }

    void checkpoint(int itemCount) {
        noteItemCount(itemCount);
        long now = System.currentTimeMillis();
        if (activeTarget != null && itemCount <= targetItemsAtStart
            && now - targetAttemptMs >= targetMaxAttemptMs) {
            Pos timedOut = activeTarget;
            clearActiveTarget();
            throw new GatherTargetTimedOut(timedOut);
        }
        if (!GatherTargetPolicy.stalledSince(lastProgressMs, now)) {
            return;
        }
        if (now - lastStallLogMs >= stallLogIntervalMs) {
            LOG.info(who + " gather stalled " + ((now - lastProgressMs) / 1000) + "s without "
                + "inventory progress at " + activeTarget);
            lastStallLogMs = now;
        }
    }

    void clearActiveTarget() {
        activeTarget = null;
        targetAttemptMs = System.currentTimeMillis();
    }

    /** After moving to a new search spot, look for nearby blocks before roaming again. */
    void resetAfterProspect(int itemCount) {
        lastItemCount = itemCount;
        targetItemsAtStart = itemCount;
        lastProgressMs = System.currentTimeMillis();
        lastStallLogMs = 0;
        activeTarget = null;
        targetAttemptMs = System.currentTimeMillis();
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

    /** Raised when one block has had no step-item progress for {@link GatherTargetPolicy#MAX_TARGET_ATTEMPT_MS}. */
    static final class GatherTargetTimedOut extends ActionFailed {
        private final Pos target;

        GatherTargetTimedOut(Pos target) {
            super("gather target timed out");
            this.target = target;
        }

        Pos target() {
            return target;
        }
    }
}