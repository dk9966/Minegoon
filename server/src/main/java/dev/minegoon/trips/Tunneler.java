package dev.minegoon.trips;

import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Digging;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.PickaxeReplenish;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.FallProbe;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Material;
import org.bukkit.Tag;

/**
 * Digging for things that do not show at the surface, and out of places a walk
 * cannot leave. Down and up are staircases, one block along for each block of
 * height, so the way back is the same stairs. At the right height it digs a
 * two-high tunnel straight ahead. Every step opens new walls for the eyes. Lava,
 * water, and open drops stop a step, and the tunnel turns instead.
 */
public final class Tunneler {

    private static final int[][] HEADINGS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private final Body body;
    private final Mover mover;
    private final Vision vision;
    private Crafter crafter;
    private int heading;
    private String lastStairFailure;

    public Tunneler(Body body, Mover mover, Vision vision) {
        this.body = body;
        this.mover = mover;
        this.vision = vision;
    }

    public void setCrafter(Crafter crafter) {
        this.crafter = crafter;
    }

    Body body() {
        return body;
    }

    /** Holds a pickaxe. Without one, rock comes out a block every few seconds, too slow to search by. */
    public boolean armed() {
        return body.main().call(() -> Arrays.stream(body.player().getInventory().getStorageContents())
            .anyMatch(stack -> stack != null && Tag.ITEMS_PICKAXES.isTagged(stack.getType())));
    }

    /** Why the last {@link #down} or {@link #up} stair run stopped short; null when it succeeded. */
    public String lastStairFailure() {
        return lastStairFailure;
    }

    /** Stairs down toward {@code y}, at most {@code steps} steps. False when every way down is blocked. */
    public boolean down(int y, int steps, Checkpoint checkpoint) {
        lastStairFailure = null;
        int startY = mover.feet().y();
        stairs(-1, y, steps, checkpoint);
        int endY = mover.feet().y();
        if (TunnelerStairProgressPolicy.madeDescentProgress(startY, endY)) {
            return true;
        }
        if (lastStairFailure == null) {
            lastStairFailure = "stair down made no y descent from y=" + startY + " to y=" + endY + " toward " + y;
        }
        return false;
    }

    /** Stairs up toward {@code y}, at most {@code steps} steps. False when every way up is blocked. */
    public boolean up(int y, int steps, Checkpoint checkpoint) {
        lastStairFailure = null;
        int startY = mover.feet().y();
        stairs(1, y, steps, checkpoint);
        int endY = mover.feet().y();
        if (TunnelerStairProgressPolicy.madeAscentProgress(startY, endY)) {
            return true;
        }
        if (lastStairFailure == null) {
            lastStairFailure = "stair up made no y ascent from y=" + startY + " to y=" + endY + " toward " + y;
        }
        return false;
    }

    /** A straight tunnel, at most {@code length} blocks. False when it cannot go on in any direction. */
    public boolean ahead(int length, Checkpoint checkpoint) {
        for (int dug = 0; dug < length; dug++) {
            checkpoint.check();
            if (!step(0)) {
                return dug > 0;
            }
        }
        return true;
    }

    /** A tunnel along a compass direction. False when it cannot even start. */
    public boolean toward(int dirX, int dirZ, int length, Checkpoint checkpoint) {
        face(dirX, dirZ);
        return ahead(length, checkpoint);
    }

    /** Heads along a compass direction; a diagonal goes along its east-west part. */
    public void face(int dirX, int dirZ) {
        int x = Integer.signum(dirX);
        int z = x != 0 ? 0 : Integer.signum(dirZ);
        for (int i = 0; i < HEADINGS.length; i++) {
            if (HEADINGS[i][0] == x && HEADINGS[i][1] == z) {
                heading = i;
            }
        }
    }

    /** Turns left or right, so the next tunnel opens fresh rock. */
    public void turn() {
        heading = (heading + (ThreadLocalRandom.current().nextBoolean() ? 1 : 3)) % HEADINGS.length;
    }

    /** Next cardinal heading for mined stairs (tries all four before giving up). */
    void turnClockwise() {
        heading = nextStairHeading(heading);
    }

    static int nextStairHeading(int heading) {
        return (heading + 1) % HEADINGS.length;
    }

    private boolean stairs(int rise, int y, int steps, Checkpoint checkpoint) {
        if (!ensurePickaxe()) {
            return false;
        }
        int taken = 0;
        int failedTurns = 0;
        int recoveriesWithoutYProgress = 0;
        while (taken < steps && Integer.compare(y, mover.feet().y()) == rise) {
            checkpoint.check();
            int yBeforeStep = mover.feet().y();
            if (stairStep(rise)) {
                taken++;
                failedTurns = 0;
                if (TunnelerStairObstaclePolicy.yProgressedTowardTarget(rise, yBeforeStep, mover.feet().y())) {
                    recoveriesWithoutYProgress = 0;
                }
                continue;
            }
            turnClockwise();
            if (TunnelerStairObstaclePolicy.recoverAfterFullCardinalCycle(++failedTurns)) {
                failedTurns = 0;
                int yBeforeRecovery = mover.feet().y();
                if (recoverStairObstacle(rise, checkpoint)) {
                    recoveriesWithoutYProgress = TunnelerStairObstaclePolicy.nextRecoveriesWithoutYProgress(
                        recoveriesWithoutYProgress, rise, yBeforeRecovery, mover.feet().y());
                    if (TunnelerStairObstaclePolicy.recoveryCapExceeded(recoveriesWithoutYProgress)) {
                        lastStairFailure = "recovery cap (" + TunnelerStairObstaclePolicy.MAX_RECOVERIES_WITHOUT_Y_PROGRESS
                            + ") without lowering y from " + yBeforeRecovery + " at " + mover.feet();
                        return taken > 0;
                    }
                    continue;
                }
                lastStairFailure = stairBlockedReason(rise);
                return taken > 0;
            }
        }
        return true;
    }

    private String stairBlockedReason(int rise) {
        int[] direction = HEADINGS[heading];
        Pos next = mover.feet().offset(direction[0], rise, direction[1]);
        return "all 4 DESCEND headings blocked at " + mover.feet() + " toward " + next + " (dig-down and sidestep failed)";
    }

    /**
     * One mined stair step along the current heading only (no four-way retries or
     * dig-down salvage), so depth descent costs about {@link StairMiningPolicy#BLOCKS_PER_DESCEND_STEP}
     * durability per y level.
     */
    private boolean stairStep(int rise) {
        int[] direction = HEADINGS[heading];
        Pos next = mover.feet().offset(direction[0], rise, direction[1]);
        if (rise < 0) {
            Pos target = next;
            boolean blocked = body.main().call(() -> TunnelerStairLiquidPolicy.blocksStairDescend(body.live(), target));
            if (blocked) {
                return false;
            }
        }
        if (mover.stepTo(next)) {
            vision.touched(next);
            return true;
        }
        return false;
    }

    /** When every cardinal stair step fails, dig down safely or sidestep up to 3 blocks. */
    private boolean recoverStairObstacle(int rise, Checkpoint checkpoint) {
        if (TunnelerStairObstaclePolicy.tryDigDownOnRecovery(rise) && safeStairDigDown() && mover.digDown()) {
            return true;
        }
        return sidestepPastStairBlock(checkpoint);
    }

    private boolean safeStairDigDown() {
        Pos feet = mover.feet();
        return body.main().call(() -> {
            BlockReader live = body.live();
            Pos under = feet.offset(0, -1, 0);
            Material below = live.type(under.x(), under.y(), under.z());
            if (below == Material.LAVA || below == Material.WATER || Blocks.water(below)) {
                return false;
            }
            if (Digging.lavaBeside(live, under.x(), under.y(), under.z())
                || Digging.floodsIfOpened(live, under.x(), under.y(), under.z())) {
                return false;
            }
            Pos land = feet.offset(0, -2, 0);
            return FallProbe.openFallBelow(live, land.x(), land.y(), land.z()) <= 3;
        });
    }

    private boolean sidestepPastStairBlock(Checkpoint checkpoint) {
        for (int[] direction : HEADINGS) {
            Pos here = mover.feet();
            // One neighbour per stepTo; at most one successful sidestep per heading attempt.
            for (int stride = 0; stride < TunnelerStairObstaclePolicy.MAX_SIDESTEP_STRIDE; stride++) {
                checkpoint.check();
                Pos along = here.offset(direction[0], 0, direction[1]);
                if (!mover.stepTo(along)) {
                    break;
                }
                face(direction[0], direction[1]);
                vision.touched(along);
                return true;
            }
        }
        return false;
    }

    private boolean ensurePickaxe() {
        if (PickaxeReplenish.ensurePickaxe(body, crafter)) {
            return true;
        }
        return false;
    }

    /**
     * One step along the heading, turning when the way is unsafe. With no safe
     * way level or down in any direction, it digs down a block and tries again
     * from there.
     */
    private boolean step(int rise) {
        for (int turns = 0; turns < HEADINGS.length; turns++) {
            int[] direction = HEADINGS[heading];
            Pos next = mover.feet().offset(direction[0], rise, direction[1]);
            if (mover.stepTo(next)) {
                vision.touched(next);
                return true;
            }
            heading = (heading + 1) % HEADINGS.length;
        }
        if (rise <= 0 && mover.digDown()) {
            return step(rise);
        }
        return false;
    }
}
