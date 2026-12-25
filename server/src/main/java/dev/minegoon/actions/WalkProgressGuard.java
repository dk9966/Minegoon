package dev.minegoon.actions;

import dev.minegoon.world.Pos;
import java.util.function.LongSupplier;

/** Separates pacing stall from a long hard cap; resets stall while closing on a target. */
final class WalkProgressGuard {

    /** Must move at least this much closer (block distance squared) to count as progress. */
    static final double CLOSER_SQ = 0.75 * 0.75;

    private final LongSupplier clock;
    private final long hardDeadlineMs;
    private final long pocketStallMs;
    private final int pocketRadiusSq;
    private Pos pocket;
    private long lastEscapeMs;
    private double closestDistSq;

    WalkProgressGuard(Pos startFeet, Pos target, long hardCapMs, long pocketStallMs, LongSupplier clock) {
        this.clock = clock;
        this.hardDeadlineMs = clock.getAsLong() + hardCapMs;
        this.pocketStallMs = pocketStallMs;
        this.pocketRadiusSq = WalkBudget.POCKET_RADIUS_SQ;
        this.pocket = startFeet;
        this.lastEscapeMs = clock.getAsLong();
        this.closestDistSq = startFeet.distanceSquared(target);
    }

    static WalkProgressGuard prospect(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.PROSPECT_HARD_CAP_MS, WalkBudget.POCKET_STALL_MS,
            System::currentTimeMillis);
    }

    static WalkProgressGuard gather(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.GATHER_WALK_MS, WalkBudget.POCKET_STALL_MS,
            System::currentTimeMillis);
    }

    static WalkProgressGuard gatherTarget(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.GATHER_TARGET_HARD_CAP_MS,
            WalkBudget.GATHER_TARGET_POCKET_STALL_MS, System::currentTimeMillis);
    }

    static WalkProgressGuard gatherStand(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.GATHER_STAND_WALK_MS,
            WalkBudget.GATHER_STAND_POCKET_STALL_MS, System::currentTimeMillis);
    }

    static WalkProgressGuard forageChase(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.FORAGE_CHASE_WALK_MS,
            WalkBudget.FORAGE_CHASE_POCKET_STALL_MS, System::currentTimeMillis);
    }

    static WalkProgressGuard pickup(Pos startFeet, Pos target) {
        return new WalkProgressGuard(startFeet, target, WalkBudget.PICKUP_WALK_MS, WalkBudget.PICKUP_POCKET_STALL_MS,
            System::currentTimeMillis);
    }

    static WalkProgressGuard huntRoam(Pos startFeet, Pos anchor) {
        return new WalkProgressGuard(startFeet, anchor, WalkBudget.HUNT_ROAM_WALK_MS,
            WalkBudget.HUNT_ROAM_POCKET_STALL_MS, System::currentTimeMillis);
    }

    void check(Pos feet, Pos target) {
        long now = clock.getAsLong();
        if (now > hardDeadlineMs) {
            throw new WalkBudget.WalkStall("walk time budget");
        }
        double distSq = feet.distanceSquared(target);
        if (distSq + CLOSER_SQ < closestDistSq) {
            closestDistSq = distSq;
            pocket = feet;
            lastEscapeMs = now;
            return;
        }
        if (feet.distanceSquared(pocket) > pocketRadiusSq) {
            pocket = feet;
            lastEscapeMs = now;
        } else if (now - lastEscapeMs >= pocketStallMs) {
            throw new WalkBudget.WalkStall("pacing in place");
        }
    }
}