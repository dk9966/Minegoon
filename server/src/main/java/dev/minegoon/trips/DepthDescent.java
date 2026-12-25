package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Mover;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
import java.util.List;
import java.util.logging.Logger;

/** Reaches a target feet y by cave passage first, then short mined stair legs. */
public final class DepthDescent {

    private static final Logger LOG = Logger.getLogger("Minegoon");
    private static final int MAX_MOVES = 400;

    private final Prospector prospector;
    private final Mover mover;
    private final Tunneler tunneler;
    /** First successful stair heading for this descent — avoids re-mining fresh tunnels each leg. */
    private int[] descentHeading;

    public DepthDescent(Prospector prospector, Mover mover, Tunneler tunneler) {
        this.prospector = prospector;
        this.mover = mover;
        this.tunneler = tunneler;
    }

    public void toY(int targetY, Checkpoint outer) {
        if (mover.feet().y() <= targetY) {
            return;
        }
        prospector.orders(new SearchOrders(List.of(Way.CAVE, Way.CAVERN), List.of()));
        Prospector.Search search = prospector.depthSearch();
        int moves = 0;
        DepthDescentProgress progress = new DepthDescentProgress(mover.feet().y());
        boolean mineDescent = false;
        try {
        while (mover.feet().y() > targetY) {
            int floorY = Math.min(progress.bestY(), mover.feet().y());
            prospector.setControlledDescentFloorY(floorY);
            prospector.touchControlledDescentFloorY();
            outer.check();
            if (++moves > MAX_MOVES) {
                throw new ActionFailed("could not reach y=" + targetY + " after " + MAX_MOVES + " moves at "
                    + mover.feet());
            }
            if (mineDescent) {
                if (!tunneler.armed()) {
                    throw new ActionFailed("no pickaxe to mine deeper at " + mover.feet());
                }
                if (!stairLeg(targetY, outer)) {
                    if (!tunneler.armed()) {
                        throw new ActionFailed("no pickaxe to mine deeper at " + mover.feet());
                    }
                    throw new ActionFailed("blocked descending toward y=" + targetY + " at " + mover.feet());
                }
                LOG.info("depth descent (mined) at " + mover.feet() + " toward y<=" + targetY);
                continue;
            }
            int beforeY = mover.feet().y();
            try {
                search.nextDepth(outer, targetY);
            } catch (Prospector.Dry dry) {
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed(dry.getMessage() + " at " + mover.feet());
                }
                progress.clearStallForMinedMode();
                mineDescent = true;
                LOG.info("depth descent stair after dry search at " + mover.feet());
                continue;
            }
            int afterY = mover.feet().y();
            if (DepthDescentPolicy.shouldAbortCaveClimb(progress.bestY(), afterY)
                || DepthDescentPolicy.shouldLockMinedAfterCaveClimb(beforeY, afterY)) {
                LOG.info("depth descent: cave climbed underground from y=" + beforeY + " to y=" + afterY
                    + ", mining stairs");
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed("blocked descending toward y=" + targetY + " at " + mover.feet());
                }
                progress.resetStallAfterStairs();
                mineDescent = true;
                continue;
            }
            progress.noteCaveMove(afterY);
            prospector.setControlledDescentFloorY(Math.min(progress.bestY(), afterY));
            if (DepthDescentPolicy.shouldForceMinedStairsAfterCave(afterY, beforeY, afterY, progress.withoutProgress())) {
                LOG.info("depth descent: deep underground cave stalled at y=" + afterY + ", mining stairs");
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed("blocked descending toward y=" + targetY + " at " + mover.feet());
                }
                progress.resetStallAfterStairs();
                mineDescent = true;
                continue;
            }
            if (progress.shouldLockMinedDescent(mover.feet().y())) {
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed("blocked descending toward y=" + targetY + " at " + mover.feet());
                }
                progress.resetStallAfterStairs();
                mineDescent = true;
            }
            LOG.info("depth descent at " + mover.feet() + " toward y<=" + targetY);
        }
        } finally {
            prospector.clearControlledDescentFloorY();
        }
    }

    private boolean stairLeg(int targetY, Checkpoint checkpoint) {
        if (!tunneler.armed()) {
            return false;
        }
        int feetY = mover.feet().y();
        int steps = DepthDescentPolicy.stairSteps(feetY, targetY);
        if (steps <= 0) {
            return true;
        }
        int floor = Math.max(targetY, feetY - steps);
        Pos feet = mover.feet();
        String before = DepthDescentPickLog.summary(tunneler.body());
        LOG.info("depth descent (mined) stair leg start at " + feet + " toward y=" + floor + " steps=" + steps + " "
            + before);
        if (descentHeading != null) {
            tunneler.face(descentHeading[0], descentHeading[1]);
            if (tunneler.down(floor, steps, checkpoint)) {
                LOG.info("depth descent (mined) stair leg end at " + mover.feet() + " "
                    + DepthDescentPickLog.summary(tunneler.body()));
                return true;
            }
        }
        List<int[]> headings = tunneler.body().main()
            .call(() -> DepthDescentStairs.safeHeadings(tunneler.body().live(), feet));
        for (int[] heading : headings) {
            tunneler.face(heading[0], heading[1]);
            if (tunneler.down(floor, steps, checkpoint)) {
                descentHeading = heading;
                LOG.info("depth descent (mined) stair leg end at " + mover.feet() + " "
                    + DepthDescentPickLog.summary(tunneler.body()));
                return true;
            }
        }
        String reason = tunneler.lastStairFailure();
        LOG.info("depth descent (mined) stair leg failed at " + mover.feet() + " "
            + DepthDescentPickLog.summary(tunneler.body()) + (reason != null ? " reason=" + reason : ""));
        return false;
    }
}