package dev.minegoon.trips;

import dev.minegoon.world.Pos;

/** When to give up on one gather target and let {@link Prospector.Search} move on. */
public final class GatherTargetPolicy {

    public static final int MAX_TRIES_PER_TARGET = 3;
    public static final long STALL_WITHOUT_PROGRESS_MS = 20_000;

    private GatherTargetPolicy() {
    }

    public static boolean exhaustedTargetAttempts(int failures) {
        return failures >= MAX_TRIES_PER_TARGET;
    }

    public static boolean stalledSince(long lastProgressEpochMs, long nowEpochMs) {
        return nowEpochMs - lastProgressEpochMs >= STALL_WITHOUT_PROGRESS_MS;
    }

    public static Pos normalizeTarget(Pos seen, Pos foot, Pos block) {
        return block != null ? block : (foot != null ? foot : seen);
    }
}