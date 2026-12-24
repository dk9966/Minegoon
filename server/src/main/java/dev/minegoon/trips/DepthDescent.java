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

    public DepthDescent(Prospector prospector, Mover mover, Tunneler tunneler) {
        this.prospector = prospector;
        this.mover = mover;
        this.tunneler = tunneler;
    }

    public void toY(int targetY, Checkpoint outer) {
        if (mover.feet().y() <= targetY) {
            return;
        }
        prospector.orders(new SearchOrders(List.of(Way.CAVE, Way.CAVERN, Way.PEAK), List.of()));
        Prospector.Search search = prospector.depthSearch();
        int moves = 0;
        int stuck = 0;
        Pos last = mover.feet();
        while (mover.feet().y() > targetY) {
            outer.check();
            if (++moves > MAX_MOVES) {
                throw new ActionFailed("could not reach y=" + targetY + " after " + MAX_MOVES + " moves at "
                    + mover.feet());
            }
            Pos feet = mover.feet();
            if (feet.equals(last)) {
                stuck++;
            } else {
                stuck = 0;
                last = feet;
            }
            if (stuck >= 3) {
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed("blocked descending toward y=" + targetY + " at " + feet);
                }
                stuck = 0;
                last = mover.feet();
                continue;
            }
            try {
                search.nextDepth(outer, targetY);
            } catch (Prospector.Dry dry) {
                if (!stairLeg(targetY, outer)) {
                    throw new ActionFailed(dry.getMessage() + " at " + mover.feet());
                }
            }
            LOG.info("depth descent at " + mover.feet() + " toward y<=" + targetY);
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
        return tunneler.down(floor, steps, checkpoint);
    }
}