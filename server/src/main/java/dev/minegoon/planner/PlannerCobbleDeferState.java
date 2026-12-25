package dev.minegoon.planner;

import dev.minegoon.planner.Cookbook.Mine;

/** Snapshot of deferred bulk cobble planning; restored when a planner branch backtracks. */
final class PlannerCobbleDeferState {

    boolean planningIronGear;
    Mine deferredBulkMine;
    int deferredBulkAmount;

    PlannerCobbleDeferState copy() {
        PlannerCobbleDeferState snap = new PlannerCobbleDeferState();
        snap.planningIronGear = planningIronGear;
        snap.deferredBulkMine = deferredBulkMine;
        snap.deferredBulkAmount = deferredBulkAmount;
        return snap;
    }

    void restoreFrom(PlannerCobbleDeferState snap) {
        planningIronGear = snap.planningIronGear;
        deferredBulkMine = snap.deferredBulkMine;
        deferredBulkAmount = snap.deferredBulkAmount;
    }
}