package dev.minegoon.actions;

import dev.minegoon.world.Pos;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Wall-clock and pacing limits so walks cannot run for many minutes. */
public final class WalkBudget {

    public static final long DEFAULT_WALK_MS = 150_000;
    public static final long PROSPECT_HARD_CAP_MS = 120_000;
    /** Legacy long gather routes; target walks use {@link #GATHER_TARGET_HARD_CAP_MS}. */
    public static final long GATHER_WALK_MS = 60_000;
    public static final long GATHER_TARGET_HARD_CAP_MS = 15_000;
    public static final long GATHER_TARGET_POCKET_STALL_MS = 10_000;
    public static final long GATHER_STAND_WALK_MS = 10_000;
    public static final long GATHER_STAND_POCKET_STALL_MS = 8_000;
    public static final long FORAGE_CHASE_WALK_MS = 12_000;
    public static final long FORAGE_CHASE_POCKET_STALL_MS = 8_000;
    public static final long HUNT_ROAM_WALK_MS = 20_000;
    public static final long HUNT_ROAM_POCKET_STALL_MS = 12_000;
    public static final long PICKUP_WALK_MS = 12_000;
    public static final long PICKUP_POCKET_STALL_MS = 10_000;
    public static final int POCKET_RADIUS_SQ = 8 * 8;
    public static final long POCKET_STALL_MS = 28_000;

    private WalkBudget() {
    }

    /** Long cave descents: hard cap is high; abort only on pacing or while failing to close on target. */
    public static Checkpoint prospect(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet, WalkProgressGuard.prospect(feet.get(), target));
    }

    /** Shorter cap while descending for iron so path mining cannot sit silent for minutes. */
    public static Checkpoint shallowIronProspect(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet,
            new WalkProgressGuard(feet.get(), target,
                dev.minegoon.trips.IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_LEG_MS,
                dev.minegoon.trips.IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_POCKET_MS,
                System::currentTimeMillis));
    }

    /** Controlled depth descent: abort cave walks that climb far above the deepest floor reached. */
    public static Checkpoint controlledDescentProspect(Checkpoint outer, Pos target, Supplier<Pos> feet,
                                                       IntSupplier descentFloorY) {
        return controlledDescentProspect(outer, target, feet, descentFloorY,
            WalkProgressGuard.prospect(feet.get(), target));
    }

    static Checkpoint controlledDescentProspect(Checkpoint outer, Pos target, Supplier<Pos> feet,
                                                IntSupplier descentFloorY, WalkProgressGuard guard) {
        return () -> {
            outer.check();
            int floor = dev.minegoon.trips.DepthDescentPolicy.effectiveDescentFloor(descentFloorY.getAsInt(),
                feet.get().y());
            if (dev.minegoon.trips.DepthDescentPolicy.caveClimbTooHigh(floor, feet.get().y())) {
                throw new WalkStall("cave climb above descent floor");
            }
            guard.check(feet.get(), target);
        };
    }

    /** First walk to a gather block; must finish before {@link dev.minegoon.trips.GatherTargetPolicy#MAX_TARGET_ATTEMPT_MS}. */
    public static Checkpoint gatherTarget(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet, WalkProgressGuard.gatherTarget(feet.get(), target));
    }

    /** Short walk to a stand cell beside wall ore after the reach walk stalls. */
    public static Checkpoint gatherStandWalk(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet, WalkProgressGuard.gatherStand(feet.get(), target));
    }

    /** Hunting chase during {@link dev.minegoon.trips.Gatherer#forage}. */
    public static Checkpoint forageChase(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet, WalkProgressGuard.forageChase(feet.get(), target));
    }

    /** Animal roam moves during {@link dev.minegoon.trips.Gatherer#hunt}. */
    public static Checkpoint huntRoam(Checkpoint outer, Pos anchor, Supplier<Pos> feet) {
        return toward(outer, anchor, feet, WalkProgressGuard.huntRoam(feet.get(), anchor));
    }

    /** Chasing a drop on the ground; abandon unreachable items quickly. */
    public static Checkpoint pickup(Checkpoint outer, Pos target, Supplier<Pos> feet) {
        return toward(outer, target, feet, WalkProgressGuard.pickup(feet.get(), target));
    }

    private static Checkpoint toward(Checkpoint outer, Pos target, Supplier<Pos> feet, WalkProgressGuard guard) {
        return () -> {
            outer.check();
            guard.check(feet.get(), target);
        };
    }

    /** Legacy helper for tests. */
    static Checkpoint guarding(Checkpoint outer, Pos startFeet, Supplier<Pos> feet, long pocketStallMs) {
        WalkProgressGuard guard = new WalkProgressGuard(startFeet, startFeet, pocketStallMs + 60_000, pocketStallMs,
            System::currentTimeMillis);
        return () -> {
            outer.check();
            guard.check(feet.get(), startFeet);
        };
    }

    /** Aborts a walk when time runs out or the body paces in one small area. */
    public static final class WalkStall extends ActionFailed {
        public WalkStall(String reason) {
            super("walk stalled: " + reason);
        }
    }
}