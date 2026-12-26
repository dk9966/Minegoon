package dev.minegoon.agent;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Records successful skill outcomes during a mission (read by {@link DoneWhen}, never emits harness lines). */
public final class SkillProgress {

    private final AtomicInteger bridgeSpansOverAir = new AtomicInteger();
    private final AtomicInteger cropPlotsPlanted = new AtomicInteger();
    private final AtomicInteger followNearSamples = new AtomicInteger();
    private final AtomicLong followPathBlocks = new AtomicLong();
    private volatile boolean hollowShelterBuilt;

    public void clear() {
        bridgeSpansOverAir.set(0);
        cropPlotsPlanted.set(0);
        followNearSamples.set(0);
        followPathBlocks.set(0);
        hollowShelterBuilt = false;
    }

    public void recordBridge(int spansOverAir) {
        if (spansOverAir > bridgeSpansOverAir.get()) {
            bridgeSpansOverAir.set(spansOverAir);
        }
    }

    public int bridgeSpansOverAir() {
        return bridgeSpansOverAir.get();
    }

    public void recordCropPlot(int planted) {
        if (planted > cropPlotsPlanted.get()) {
            cropPlotsPlanted.set(planted);
        }
    }

    public int cropPlotsPlanted() {
        return cropPlotsPlanted.get();
    }

    public void recordHollowShelterBuilt() {
        hollowShelterBuilt = true;
    }

    public boolean hollowShelterBuilt() {
        return hollowShelterBuilt;
    }

    public void recordFollowNearSample() {
        followNearSamples.incrementAndGet();
    }

    public void addFollowPathBlocks(double blocks) {
        if (blocks > 0) {
            followPathBlocks.addAndGet(Math.round(blocks));
        }
    }

    public int followNearSamples() {
        return followNearSamples.get();
    }

    public long followPathBlocks() {
        return followPathBlocks.get();
    }
}