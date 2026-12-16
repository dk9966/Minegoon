package dev.minegoon.agent;

import dev.minegoon.world.Pos;
import java.util.ArrayDeque;
import java.util.Deque;

/** Detects standing still, back-and-forth loops, and revisiting the same spot. */
public final class ProgressWatch {

    static final int STAND_STILL_BLOCKS = 2;
    static final long STAND_STILL_MS = 2 * 60_000L;
    static final int LOOP_SAMPLES = 12;
    static final int LOOP_WINDOW = 3;

    private Pos last = null;
    private long lastMovedAt;
    private final Deque<Pos> trail = new ArrayDeque<>();

    public synchronized void reset(long now) {
        last = null;
        lastMovedAt = now;
        trail.clear();
    }

    /** Called each supervisor tick with the helper's feet cell. */
    public synchronized void sample(Pos feet, long now) {
        if (last == null) {
            last = feet;
            lastMovedAt = now;
            push(feet);
            return;
        }
        if (last.distanceSquared(feet) > STAND_STILL_BLOCKS * STAND_STILL_BLOCKS) {
            last = feet;
            lastMovedAt = now;
            push(feet);
        }
    }

    public synchronized boolean stoodStill(long now) {
        return last != null && now - lastMovedAt >= STAND_STILL_MS;
    }

    /** True when the trail ping-pongs between two cells or revisits one cell too often. */
    public synchronized boolean looping() {
        if (trail.size() < LOOP_SAMPLES) {
            return false;
        }
        Pos[] samples = trail.toArray(Pos[]::new);
        int n = samples.length;
        int same = 0;
        for (int i = 1; i < n; i++) {
            if (samples[i].equals(samples[i - 1])) {
                same++;
            }
        }
        if (same >= LOOP_WINDOW) {
            return true;
        }
        for (int i = 2; i < n; i++) {
            if (samples[i].equals(samples[i - 2]) && !samples[i].equals(samples[i - 1])) {
                return true;
            }
        }
        for (int i = LOOP_WINDOW; i < n; i++) {
            Pos earlier = samples[i - LOOP_WINDOW];
            Pos now = samples[i];
            if (earlier.equals(now) && !now.equals(samples[i - 1])) {
                return true;
            }
        }
        return false;
    }

    private void push(Pos feet) {
        trail.addLast(feet);
        while (trail.size() > LOOP_SAMPLES) {
            trail.removeFirst();
        }
    }
}