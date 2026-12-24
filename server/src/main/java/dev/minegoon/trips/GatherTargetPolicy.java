package dev.minegoon.trips;

import dev.minegoon.world.Pos;

/** When to give up on one gather target and let {@link Prospector.Search} move on. */
public final class GatherTargetPolicy {

    public static final int MAX_TRIES_PER_TARGET = 3;
    public static final int MAX_NON_PRODUCTIVE_DIGS = 3;
    public static final long STALL_WITHOUT_PROGRESS_MS = 20_000;
    /** Walk + mine + pickup on one block before {@link Gatherer} skips it. */
    public static final long MAX_TARGET_ATTEMPT_MS = 28_000;

    private GatherTargetPolicy() {
    }

    public static boolean exhaustedTargetAttempts(int failures) {
        return failures >= MAX_TRIES_PER_TARGET;
    }

    public static boolean tooManyNonProductiveDigs(int digs) {
        return digs >= MAX_NON_PRODUCTIVE_DIGS;
    }

    public static boolean stalledSince(long lastProgressEpochMs, long nowEpochMs) {
        return nowEpochMs - lastProgressEpochMs >= STALL_WITHOUT_PROGRESS_MS;
    }

    public static Pos normalizeTarget(Pos seen, Pos foot, Pos block) {
        return block != null ? block : (foot != null ? foot : seen);
    }
}