package dev.minegoon.actions;

import static dev.minegoon.world.Traits.CLIMBABLE;
import static dev.minegoon.world.Traits.FRAGILE;
import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;
import static dev.minegoon.world.Traits.OPENABLE;
import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.REPLACEABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.Traits.UNKNOWN;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Clearance;
import dev.minegoon.world.Goal;
import dev.minegoon.world.PillarHeadroom;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.Traits;
import dev.minegoon.world.path.CaveSafety;
import dev.minegoon.trips.StairMiningPolicy;
import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Path;
import dev.minegoon.world.path.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Drives the body along a route with the keys a player would press, one game
 * tick at a time: forward, strafe, sprint and jump, head turned the way it goes.
 * It runs along the ground, in a straight line where it can, and jumps to go up,
 * over a gap, out of water, or for speed down a long straight run. Under water
 * it swims flat, and across open water it rows, getting into the boat at the
 * crossing's first step and out at the step after its last. Blocks in the way are dug, doors and gates opened
 * and closed again behind, and missing floors placed, from the live world just
 * before the step that needs them. Every tick it works out which step the body is on
 * from where the body really is, so being pushed back or carried ahead does not
 * derail it. It gives up, for a replan, when the body is somewhere the route
 * does not go, or a step runs well over its planned ticks.
 */
public final class PathExecutor {

    /** Ticks of route left when the next leg of a long walk starts planning. */
    public static final double PLAN_AHEAD = 150;

    private static final Logger LOG = Logger.getLogger("Minegoon");
    /**
     * A leap over a gap, or a straight line cut across the grid, covers several
     * steps at once, and where the body comes down still has to count as on the route.
     */
    private static final int LOOK_AHEAD = 8;
    private static final int LOOK_BACK = 3;
    private static final int OFF_ROUTE_TICKS = 40;
    private static final int OFF_ROUTE_TICKS_NEAR_SHAFT = 5;
    private static final double OFF_ROUTE_FAR = 3;
    static final double LETHAL_DRIFT_ABORT = 1.5;
    public static final int PILLAR_STEP_SLACK = 28;
    private static final int STEP_SLACK = 100;
    private static final int MAX_DIGS = 12;
    private static final int FLAKY_FAILS = 3;
    /** Same move/cell failing this many times ends the walk leg instead of spinning on one step. */
    static final int STEP_FAULT_LIMIT = 3;
    private static final int MAX_UNTRUSTED = 512;
    /** Closer than this to the centre, the 0.6-wide body is wholly inside its column, so nothing beside it catches it going up or down. */
    private static final double CENTERED = 0.15;
    private static final double ARRIVED = 0.1;
    /** Closer than this to a centre it must stop on, the body creeps so it does not overshoot. */
    private static final double SLOW_DOWN = 0.6;
    /** A running jump leaves from this far past the centre of the last block: the edge, with a tick to spare. */
    private static final double TAKE_OFF = 0.45;
    private static final double ASCEND_JUMP = 1.2;
    /** Closer than this to a step's line, the 0.6-wide body rises wholly inside the step's columns. */
    private static final double LINED_UP = 0.2;
    /** How far ahead on a step's line the legs aim while squaring up to it. */
    private static final double LEAD = 0.3;
    private static final double HALF_WIDTH = 0.3;
    /** The head turns only to a point at least this far off, or a tiny offset swings it right round. */
    private static final double LOOK_NEAR = 1;
    /** Blocks of straight line ahead a running jump needs. A sprint-jump carries about four. */
    private static final double RUNWAY = 6;
    /** Blocks a tick: a walk or faster, so a jump never starts from a standstill or a turn. */
    private static final double RUNNING = 0.2;
    /** How closely the last tick's movement points at the block ahead for a running jump: within about 8 degrees. */
    private static final double STRAIGHT = Math.cos(Math.toRadians(8));
    /** Sprinting is for running forward, not for a sidestep onto a centre. */
    private static final float SPRINT_FORWARD = 0.8f;
    /** Spacing of the points checked along a straight line ahead, well under the body's width. */
    private static final double SIGHT_STEP = 0.25;
    /** Feet this far above the block's floor clear the block about to be placed under them. */
    private static final double PILLAR_PLACE = 1.02;
    private static final float CREEP = 0.4f;
    /** A boat this close to the centre of its last block is near enough to get out onto the next. */
    private static final double MOORED = 1;
    /** Blocks a tick: a boat this slow has come to rest. */
    private static final double RESTING = 0.05;
    /** Blocks of open water the boat steers for at once, so it runs on through the route's corners. */
    private static final int ROW_AHEAD = 3;

    private sealed interface Order {
    }

    private record Go() implements Order {
    }

    private record Dig(Pos cell) implements Order {
    }

    private record Board(Pos cell) implements Order {
    }

    /** Out of the boat toward {@code toward}, the next step's end. */
    private record Land(Pos toward) implements Order {
    }

    private record Done() implements Order {
    }

    private record Failed(String why) implements Order {
    }

    private static final Order GO = new Go();
    private static final Order DONE = new Done();
    /**
     * The checkpoint runs this often. Its reads of the world take the worker away
     * for a tick or more, and keys are held only for the tick they are pressed, so
     * at every step it would leave a running body coasting on a third of its ticks.
     */
    private static final int CHECK_TICKS = 20;

    private final Body body;
    private final Miner miner;
    private final Placer placer;
    private final Boating boating;
    /** Cells closed for the current route leg. */
    private final Set<Pos> legRefused = ConcurrentHashMap.newKeySet();
    private RouteMemory routeMemory;
    private Crafter crafter;
    private boolean pickaxeReplenishAttempted;
    private final Set<Pos> untrusted = ConcurrentHashMap.newKeySet();
    private final Map<Pos, Integer> failures = new ConcurrentHashMap<>();
    private final Map<StepFault, Integer> stepFaults = new ConcurrentHashMap<>();
    private volatile boolean pillarBlockedForWalk;
    private volatile boolean lastFailureLiquidBehind;
    /** Doors and gates opened on the way, to close once the body is through, on this route or the next. Main thread. */
    private final List<Pos> opened = new ArrayList<>();

    public PathExecutor(Body body, Miner miner, Placer placer, Boating boating) {
        this.body = body;
        this.miner = miner;
        this.placer = placer;
        this.boating = boating;
    }

    public void bindRouteMemory(RouteMemory memory) {
        this.routeMemory = memory;
    }

    public void bindCrafter(Crafter crafter) {
        this.crafter = crafter;
    }

    /** {@code digging}, with every refused cell closed, so the next route goes round them. */
    public Clearance closing(Clearance digging) {
        return (world, x, y, z) -> {
            Pos cell = new Pos(x, y, z);
            if (routeMemory != null && routeMemory.refused(cell)) {
                return Clearance.IMPOSSIBLE;
            }
            return !legRefused.isEmpty() && legRefused.contains(cell)
                ? Clearance.IMPOSSIBLE : digging.cost(world, x, y, z);
        };
    }

    /** {@code terrain}, with every untrusted cell read as unknown, which no route enters or stands on. */
    public Terrain untrusting(Terrain terrain) {
        return new Terrain() {
            @Override
            public int traits(int x, int y, int z) {
                return !untrusted.isEmpty() && untrusted.contains(new Pos(x, y, z))
                    ? Traits.UNKNOWN : terrain.traits(x, y, z);
            }

            @Override
            public double breakTicks(int x, int y, int z) {
                return terrain.breakTicks(x, y, z);
            }

            @Override
            public BlockReader blocks() {
                return terrain.blocks();
            }
        };
    }

    /** Starts a new route leg; skill-level {@link RouteMemory} stays until cleared. */
    public void beginLeg() {
        legRefused.clear();
        stepFaults.clear();
        pickaxeReplenishAttempted = false;
        lastFailureLiquidBehind = false;
        pillarBlockedForWalk = routeMemory != null && routeMemory.avoidPillar();
    }

    public boolean lastFailureLiquidBehind() {
        return lastFailureLiquidBehind;
    }

    /** Persists this leg's refused cells into bound route memory. */
    public void endLeg() {
        if (routeMemory != null) {
            routeMemory.refuseAll(legRefused);
            if (pillarBlockedForWalk) {
                routeMemory.setAvoidPillar(true);
            }
        }
    }

    /** When true, the current walk should plan routes without pillar steps. */
    public boolean pillarsBlockedForWalk() {
        return pillarBlockedForWalk;
    }

    record StepFault(Move move, Pos cell, String kind) {
    }

    static boolean tripCircuit(Map<StepFault, Integer> faults, StepFault key, int limit) {
        return faults.merge(key, 1, Integer::sum) >= limit;
    }

    private void blockPillarsNow() {
        pillarBlockedForWalk = true;
        if (routeMemory != null) {
            routeMemory.setAvoidPillar(true);
        }
    }

    private boolean registerStepFault(Step step, String kind) {
        StepFault key = new StepFault(step.move(), step.to(), kind);
        legRefused.add(step.to());
        if (routeMemory != null) {
            routeMemory.refuse(step.to());
        }
        if ("vine".equals(kind)) {
            legRefused.add(step.from());
            if (routeMemory != null) {
                routeMemory.refuse(step.from());
            }
        }
        if (step.move() == Move.PILLAR || "pillar".equals(kind)) {
            blockPillarsNow();
        }
        int limit = "vine".equals(kind) ? 1 : STEP_FAULT_LIMIT;
        return tripCircuit(stepFaults, key, limit);
    }

    private Order failStep(Step step, String kind, String message) {
        if (step.move() == Move.PILLAR || "pillar".equals(kind)) {
            blockPillarsNow();
        }
        if (registerStepFault(step, kind)) {
            return new Failed("route step blocked " + STEP_FAULT_LIMIT + " times on " + step + ": " + message);
        }
        flaky(step.to());
        return new Failed(message);
    }

    /**
     * A step into this cell failed again: the body slid off a leaf edge, caught
     * on a vine, or bounced back, the same way each time a route is planned
     * through it. Closed for good after {@link #FLAKY_FAILS}, so the next route
     * finds another way instead of retrying it forever.
     */
    private void flaky(Pos cell) {
        if (failures.merge(cell, 1, Integer::sum) >= FLAKY_FAILS && untrusted.size() < MAX_UNTRUSTED) {
            untrusted.add(cell);
        }
    }

    /**
     * Follows the route to its end. False when it had to give up. {@code nearEnd}
     * runs once, on this thread, when less than {@link #PLAN_AHEAD} ticks are left.
     * Worker thread.
     */
    public boolean follow(Path path, Checkpoint checkpoint, Runnable nearEnd) {
        if (path.steps().isEmpty()) {
            return true;
        }
        beginLeg();
        Run run = new Run(path.steps());
        Runnable pending = nearEnd;
        int sinceCheck = 0;
        while (true) {
            switch (body.main().tick(run::tick)) {
                case Go go -> {
                }
                case Dig dig -> {
                    Receipt receipt = mineOnRoute(dig.cell(), checkpoint);
                    if (!receipt.confirmed()) {
                        legRefused.add(dig.cell());
                        if (routeMemory != null) {
                            routeMemory.refuse(dig.cell());
                        }
                        if (PickaxeReplenish.needsPickaxeFailure(receipt.observed())
                            && (routeMemory != null && routeMemory.pickaxeMiningBlocked()
                            || !PickaxeReplenish.canReplenish(body, crafter))) {
                            return gaveUp("no pickaxe to mine");
                        }
                        if (dev.minegoon.actions.Digging.liquidBehindFailure(receipt.observed())) {
                            return gaveUp(receipt.toString());
                        }
                        if (untrusted.size() < MAX_UNTRUSTED) {
                            untrusted.add(dig.cell());
                        }
                        flaky(dig.cell());
                        return gaveUp(receipt.toString());
                    }
                }
                case Board board -> {
                    if (!boating.board(board.cell())) {
                        flaky(board.cell());
                        return gaveUp("could not get into a boat at " + board.cell());
                    }
                }
                case Land land -> boating.land(land.toward());
                case Done done -> {
                    endLeg();
                    return true;
                }
                case Failed failed -> {
                    endLeg();
                    return gaveUp(failed.why());
                }
            }
            if (++sinceCheck >= CHECK_TICKS) {
                checkpoint.check();
                sinceCheck = 0;
            }
            if (pending != null && run.remaining() < PLAN_AHEAD) {
                pending.run();
                pending = null;
            }
        }
    }

    private boolean gaveUp(String why) {
        lastFailureLiquidBehind = dev.minegoon.actions.Digging.liquidBehindFailure(why);
        LOG.info(body.helper().name() + " route: " + why);
        return false;
    }

    private Receipt mineOnRoute(Pos cell, Checkpoint checkpoint) {
        if (routeMemory != null && routeMemory.pickaxeMiningBlocked()
            && body.main().call(() -> Digging.requiresPickaxeToMine(body.live(), cell.x(), cell.y(), cell.z()))) {
            return new Receipt("mine", false, "needs a pickaxe to mine deepslate");
        }
        Receipt receipt = miner.mine(cell, false, false, checkpoint);
        if (receipt.confirmed() || !PickaxeReplenish.needsPickaxeFailure(receipt.observed())) {
            return receipt;
        }
        if (!pickaxeReplenishAttempted && crafter != null && PickaxeReplenish.ensurePickaxe(body, crafter)) {
            pickaxeReplenishAttempted = true;
            return miner.mine(cell, false, false, checkpoint);
        }
        pickaxeReplenishAttempted = true;
        if (!PickaxeReplenish.canReplenish(body, crafter)) {
            if (routeMemory != null) {
                routeMemory.setPickaxeMiningBlocked(true);
            }
        }
        if (body.main().call(() -> Digging.requiresPickaxeToMine(body.live(), cell.x(), cell.y(), cell.z()))) {
            if (routeMemory != null) {
                routeMemory.refuse(cell);
            }
            legRefused.add(cell);
        }
        return receipt;
    }

    /** One route being driven. Every method but {@link #remaining} runs on the main thread. */
    private final class Run {
        private final List<Step> steps;
        private final double[] after;
        private int index;
        /** Only a step never reached before starts a new clock, so a body slipping back and forth cannot go on forever. */
        private int furthest;
        private int stepTicks;
        private int routeTicks;
        private int offRoute;
        private int digs;
        private Location last;
        /** How far the body went over the last tick. */
        private Vector moved = new Vector();

        Run(List<Step> steps) {
            this.steps = steps;
            this.after = new double[steps.size() + 1];
            for (int i = steps.size() - 1; i >= 0; i--) {
                after[i] = after[i + 1] + steps.get(i).cost();
            }
        }

        double remaining() {
            return after[index];
        }

        Order tick() {
            Player player = body.player();
            Location at = player.getLocation();
            moved = last == null ? new Vector() : at.toVector().subtract(last.toVector());
            last = at;
            closeBehind(player);
            Step step = steps.get(index);
            // A vine under the feet makes forward climb instead of walk. Break it before the step is judged,
            // but only over a floor: a body hanging on the vine would fall.
            Pos occupied = Pos.standing(at);
            if (!climbs(step) && !climbs(next(index)) && vine(body.live(), occupied)
                && step.move().horizontal() && solidGroundNearFeet(body.live(), occupied)) {
                return new Dig(occupied);
            }
            Pos feet = feet(at, player);
            routeTicks++;
            boolean shaftHazard = shaftHazard(body.live(), feet);
            if (sync(feet, Boating.ridden(player) != null)) {
                offRoute = 0;
            } else {
                double driftLimit = shaftHazard ? LETHAL_DRIFT_ABORT : OFF_ROUTE_FAR;
                double lateral = lateralDrift(steps.get(index), at);
                int tickLimit = shaftHazard ? OFF_ROUTE_TICKS_NEAR_SHAFT : OFF_ROUTE_TICKS;
                if (shaftHazard && lateral > LETHAL_DRIFT_ABORT) {
                    body.helper().drive(new Controls(0, 0, false, false, true));
                    return new Failed("drifted off ledge on " + steps.get(index) + ", " + state(player));
                }
                if (++offRoute > tickLimit || away(at) > driftLimit) {
                    flaky(steps.get(index).to());
                    if (shaftHazard) {
                        body.helper().drive(new Controls(0, 0, false, false, true));
                    }
                    return new Failed("off the route on " + steps.get(index) + ", " + state(player));
                }
            }
            while (finished(steps.get(index), next(index), feet, at, player)) {
                moveTo(index + 1);
                if (index == steps.size()) {
                    return DONE;
                }
            }
            step = steps.get(index);
            int slack = switch (step.move()) {
                case PILLAR -> PILLAR_STEP_SLACK;
                case DOWNWARD, DESCEND -> 22;
                case CLIMB_DOWN -> 28;
                default -> 40;
            };
            if (++stepTicks > steps.get(furthest).cost() + slack) {
                BlockReader live = body.live();
                String kind = step.move() == Move.CLIMB_DOWN && vineOnStep(live, step) ? "vine" : "stuck";
                return failStep(step, kind, "too long on " + step + ", " + state(player));
            }
            Order prepared = prepare(step, feet, at, player);
            if (prepared != null) {
                return prepared;
            }
            body.helper().drive(controls(step, next(index), at, player));
            return GO;
        }

        /**
         * The feet block. A swimming body bobs below the surface it swims along, so one
         * block low still counts. A jump lifts the feet into the block above the route;
         * that still counts as the block under them, or the route thinks the jump left it
         * and turns back. In a boat, the water the boat floats in.
         */
        private Pos feet(Location at, Player player) {
            Boat boat = Boating.ridden(player);
            if (boat != null) {
                return Boating.cell(boat);
            }
            if (player.isInWater()) {
                Pos feet = Pos.standing(at);
                Pos above = feet.offset(0, 1, 0);
                Step step = steps.get(index);
                return !step.allows(feet) && step.allows(above) ? above : feet;
            }
            Pos feet = Footing.of(player, body.live());
            if (!FakePlayer.grounded(player) && !FakePlayer.climbing(player)) {
                Pos below = feet.offset(0, -1, 0);
                if (!onRoute(feet) && onRoute(below)) {
                    return below;
                }
            }
            return feet;
        }

        private boolean onRoute(Pos cell) {
            int from = Math.max(0, index - LOOK_BACK);
            int to = Math.min(steps.size(), index + 1 + LOOK_AHEAD);
            for (int i = from; i < to; i++) {
                if (steps.get(i).allows(cell)) {
                    return true;
                }
            }
            return false;
        }

        /** Where the body is and what is around it, for a give-up message someone can act on. */
        private String state(Player player) {
            Location at = player.getLocation();
            Step step = steps.get(index);
            BlockReader live = body.live();
            Pos to = step.to();
            Vector velocity = player.getVelocity();
            return String.format("body at %.2f %.2f %.2f facing %.0f moving %.2f %.2f %.2f%s%s%s%s, to %s/%s over %s,"
                    + " %d ticks on the step and %d on the route",
                at.getX(), at.getY(), at.getZ(), at.getYaw(), velocity.getX(), velocity.getY(), velocity.getZ(),
                FakePlayer.grounded(player) ? " grounded" : "", player.isInWater() ? " wet" : "",
                FakePlayer.climbing(player) ? " climbing" : "", Boating.ridden(player) != null ? " aboard" : "",
                name(live, to), name(live, to.offset(0, 1, 0)),
                name(live, to.offset(0, -1, 0)), stepTicks, routeTicks);
        }

        /** Finds the step the body is on, a few back or ahead of the last one. */
        private boolean sync(Pos feet, boolean aboard) {
            if (on(steps.get(index), feet, aboard)) {
                return true;
            }
            for (int j = index + 1; j < Math.min(steps.size(), index + 1 + LOOK_AHEAD); j++) {
                if (on(steps.get(j), feet, aboard)) {
                    moveTo(j);
                    return true;
                }
            }
            for (int j = index - 1; j >= Math.max(0, index - LOOK_BACK); j--) {
                if (on(steps.get(j), feet, aboard)) {
                    moveTo(j);
                    return true;
                }
            }
            return false;
        }

        private void moveTo(int step) {
            if (step > furthest) {
                furthest = step;
                stepTicks = 0;
                digs = 0;
            }
            index = step;
        }

        private Step next(int i) {
            return i + 1 < steps.size() ? steps.get(i + 1) : null;
        }

        private double away(Location at) {
            Pos to = steps.get(index).to();
            return Math.hypot(to.x() + 0.5 - at.getX(), to.z() + 0.5 - at.getZ());
        }

        private static double lateralDrift(Step step, Location at) {
            double colX = step.from().x() + 0.5;
            double colZ = step.from().z() + 0.5;
            return Math.hypot(at.getX() - colX, at.getZ() - colZ);
        }

        /**
         * In the step's end block and steady there; centred too, unless the route
         * goes straight on. A boat about to be left only has to come to rest near its end block.
         */
        private boolean finished(Step step, Step next, Pos feet, Location at, Player player) {
            if (step.move() == Move.ROW && !rows(next)) {
                return feet.y() == step.to().y() && offCentre(step.to(), at) <= MOORED
                    && Math.hypot(moved.getX(), moved.getZ()) <= RESTING;
            }
            if (!feet.equals(step.to()) || !settled(player)) {
                return false;
            }
            if (!bridgeSupportReady(body.live(), step)) {
                return false;
            }
            return !needsCentre(next) || offCentre(step.to(), at) <= CENTERED;
        }

        /**
         * Digs what is in the way and places a missing floor, while the body stands
         * at the step's start. Sand or gravel can fall back into a cell already dug,
         * under a body that has moved on along the step, so that is dug again from
         * wherever the body stands.
         */
        private Order prepare(Step step, Pos feet, Location at, Player player) {
            boolean aboard = Boating.ridden(player) != null;
            if (aboard != (step.move() == Move.ROW)) {
                return aboard ? new Land(step.to()) : new Board(step.to());
            }
            boolean atStart = feet.equals(step.from());
            if (!atStart && !FakePlayer.grounded(player)) {
                return null;
            }
            if (atStart && step.move() == Move.DOWNWARD && offCentre(step.from(), at) > CENTERED) {
                return null;
            }
            BlockReader live = body.live();
            if (step.move() == Move.CLIMB_UP && !has(traits(live, step.to()), CLIMBABLE)) {
                legRefused.add(step.to());
                if (routeMemory != null) {
                    routeMemory.refuse(step.to());
                }
                return new Failed("nothing to climb at " + step.to() + " for " + step);
            }
            if (step.move() == Move.CLIMB_DOWN) {
                for (Pos cell : List.of(step.from().offset(0, 1, 0), step.from(), step.to())) {
                    if (vine(live, cell) && inReach(player, cell)) {
                        return new Dig(cell);
                    }
                }
            }
            if (step.move().horizontal() && !climbs(next(index))) {
                for (Pos cell : List.of(step.to(), step.to().offset(0, 1, 0))) {
                    // A long fall's landing can be a vine far below. Digging it from up
                    // here fails the whole route, so only break a vine already in reach.
                    if (vine(live, cell) && inReach(player, cell)) {
                        return new Dig(cell);
                    }
                }
            }
            List<Pos> toClear = step.move() == Move.PILLAR
                ? PillarHeadroom.cellsToClear(live, step.from())
                : step.clears();
            for (Pos cell : toClear) {
                int traits = traits(live, cell);
                if (has(traits, PASSABLE)) {
                    continue;
                }
                if (has(traits, OPENABLE)) {
                    if (!isOpen(live, cell) && !open(player, cell)) {
                        flaky(cell);
                        return new Failed("could not open the " + name(live, cell) + " at " + cell + " for " + step);
                    }
                    continue;
                }
                int digLimit = step.move() == Move.DESCEND ? StairMiningPolicy.BLOCKS_PER_DESCEND_STEP : MAX_DIGS;
                if (has(traits, HARMFUL | UNKNOWN) || ++digs > digLimit) {
                    legRefused.add(cell);
                    if (routeMemory != null) {
                        routeMemory.refuse(cell);
                    }
                    return new Failed("cannot clear " + cell + " for " + step);
                }
                if (!inReach(player, cell)) {
                    legRefused.add(cell);
                    return new Failed("cannot clear out of reach " + cell + " for " + step);
                }
                return new Dig(cell);
            }
            Pos floor = step.floor();
            if (step.move() == Move.PILLAR) {
                Pos underfoot = step.from().offset(0, -1, 0);
                if (!FakePlayer.grounded(player)) {
                    return GO;
                }
                if (!has(traits(live, underfoot), STANDABLE)) {
                    blockPillarsNow();
                    return new Failed("pillar needs solid ground underfoot at " + underfoot + " ("
                        + name(live, underfoot) + "), not air for " + step);
                }
                String headroom = PillarHeadroom.blockReason(live, step.from());
                if (headroom != null && PillarHeadroom.cellsToClear(live, step.from()).isEmpty()) {
                    blockPillarsNow();
                    return new Failed("pillar " + headroom + " at " + step.from() + " for " + step);
                }
            }
            if (atStart && floor != null && step.move() != Move.PILLAR && missingFloor(live, step, floor)) {
                if (!FakePlayer.grounded(player)) {
                    return GO;
                }
                if (!placer.placeAt(floor)) {
                    if (steps.stream().anyMatch(s -> s.move() == Move.PILLAR)) {
                        blockPillarsNow();
                    }
                    return new Failed("could not place a block at " + floor);
                }
            }
            return null;
        }

        /**
         * The head and the legs work apart, as a player's do. The head turns to
         * where the route goes, steadily. The legs press forward and strafe toward
         * where the body must be, so getting onto a centre close by, or back to one
         * just overshot, never swings the head round.
         */
        private Controls controls(Step step, Step next, Location at, Player player) {
            if (step.move() == Move.DIVE) {
                return Swimming.toward(player, step.to());
            }
            if (step.move() == Move.ROW) {
                return row(player);
            }
            Pos to = step.to();
            double distance = offCentre(to, at);
            boolean grounded = FakePlayer.grounded(player);
            boolean wet = player.isInWater();
            Pos toward = ahead(step, at);
            // In the air the head stays as it left the ground; turning there is what looks like a spin.
            if (settled(player)) {
                face(toward, at, player);
            }
            // Only the block the route has to stop on is taken slowly. Easing off on every
            // centre cuts the speed the sprint had just built up.
            boolean stop = needsCentre(next);
            float press = 1;
            if (stop && distance <= ARRIVED) {
                press = 0;
            } else if (stop && distance < SLOW_DOWN) {
                press = CREEP;
            }
            boolean ledge = grounded && cautiousLedge(step, body.live(), at);
            boolean sprint = press == 1f && step.move().horizontal() && !ledge;
            boolean jump = shouldJumpInWater(step, at.getY(), wet);
            switch (step.move()) {
                case TRAVERSE, DIAGONAL -> jump |= grounded && (runway(step, toward, at) || bump(player, at));
                case SWIM, DESCEND, FALL -> jump |= grounded && bump(player, at);
                case ASCEND -> jump |= (grounded || FakePlayer.climbing(player)) && distance < ASCEND_JUMP
                    && across(step, at) <= LINED_UP;
                case PARKOUR -> {
                    sprint = true;
                    jump |= grounded && along(step, at) >= TAKE_OFF;
                }
                case PILLAR -> {
                    press = grounded && distance > CENTERED ? CREEP : 0;
                    jump |= press == 0 && grounded;
                    Pos cell = step.from();
                    if (!grounded && at.getY() >= cell.y() + PILLAR_PLACE && has(traits(body.live(), cell), REPLACEABLE)
                        && PillarHeadroom.canPlaceAfterClear(body.live(), step.from())) {
                        placer.placeAt(cell);
                    }
                }
                case CLIMB_UP -> {
                    press = distance > CENTERED ? CREEP : 0;
                    jump = true;
                }
                case CLIMB_DOWN -> {
                    BlockReader live = body.live();
                    if (vine(live, step.to()) || vine(live, step.from())) {
                        press = 0;
                        jump = false;
                    } else {
                        press = distance > CENTERED && !FakePlayer.climbing(player) ? CREEP : 0;
                    }
                }
                case DOWNWARD -> press = distance > CENTERED && !FakePlayer.climbing(player) ? CREEP : 0;
            }
            if (ledge && press > 0) {
                press = CREEP;
            }
            // Sneaking guards horizontal edges; never on DESCEND/FALL or the body won't step off the block.
            boolean bridging = bridgeStep(step);
            boolean hold = sneakHold(step, ledge || bridging, grounded, player, jump);
            if (bridging && !bridgeSupportReady(body.live(), step)) {
                hold = true;
                press = Math.min(press, CREEP);
            }
            double x = toward.x() + 0.5 - at.getX();
            double z = toward.z() + 0.5 - at.getZ();
            // Rising beside the column, the shoulder catches whatever stands next to the step. Square up to its line first.
            if (step.move() == Move.ASCEND && across(step, at) > LINED_UP) {
                double lead = Math.min(along(step, at) + LEAD, 1);
                x = step.from().x() + 0.5 + step.dx() * lead - at.getX();
                z = step.from().z() + 0.5 + step.dz() * lead - at.getZ();
            }
            double yaw = Math.toRadians(player.getLocation().getYaw());
            double length = Math.max(Math.hypot(x, z), 1e-6);
            float forward = (float) (press * (z * Math.cos(yaw) - x * Math.sin(yaw)) / length);
            float strafe = (float) (press * (x * Math.cos(yaw) + z * Math.sin(yaw)) / length);
            // Lying flat to swim, the eyes are under the surface. Not sprinting stands the body up.
            sprint &= forward >= SPRINT_FORWARD && !player.isSwimming();
            return new Controls(forward, strafe, jump, sprint && !hold, hold);
        }

        /** Steers for the farthest of the next few blocks of the crossing, coming to rest on its last. */
        private Controls row(Player player) {
            int last = index;
            while (last < Math.min(steps.size() - 1, index + ROW_AHEAD) && rows(steps.get(last + 1))) {
                last++;
            }
            return boating.steer(player, steps.get(last).to(), !rows(next(last)));
        }

        /**
         * Where the legs head: the farthest block ahead the body can walk to in a
         * straight line without leaving the route, so a route that steps around
         * the grid is walked as one line. The step's own end otherwise.
         */
        private Pos ahead(Step step, Location at) {
            int last = index;
            if (plain(step)) {
                while (last + 1 < Math.min(steps.size(), index + LOOK_AHEAD) && plain(steps.get(last + 1))) {
                    last++;
                }
            }
            for (int k = last; k > index; k--) {
                if (inSight(steps.get(k).to(), k, at)) {
                    return steps.get(k).to();
                }
            }
            return step.to();
        }

        /**
         * Turns the head toward {@code toward} unless it is closer than {@link #LOOK_NEAR}.
         * Facing a point right beside the body, a tiny offset turns the head right
         * round; the legs finish those last steps on their own.
         */
        private void face(Pos toward, Location at, Player player) {
            if (offCentre(toward, at) >= LOOK_NEAR) {
                Look.toward(player, toward.x() + 0.5, toward.z() + 0.5);
            }
        }

        /**
         * A running jump on flat ground, only while the body already runs straight
         * at a block at least {@link #RUNWAY} away, along a line with room to jump
         * and no farmland to trample. A jump lands well before that block, so the
         * head never has to turn in the air and the run never overshoots a turn.
         */
        private boolean runway(Step step, Pos toward, Location at) {
            double x = toward.x() + 0.5 - at.getX();
            double z = toward.z() + 0.5 - at.getZ();
            double length = Math.hypot(x, z);
            double speed = Math.hypot(moved.getX(), moved.getZ());
            if (!plain(step) || length < RUNWAY || speed < RUNNING
                || (moved.getX() * x + moved.getZ() * z) / (speed * length) < STRAIGHT) {
                return false;
            }
            return everyPoint(at, toward, (px, pz) -> {
                Pos centre = new Pos((int) Math.floor(px), toward.y(), (int) Math.floor(pz));
                return !has(traits(body.live(), centre.offset(0, -1, 0)), FRAGILE)
                    && corners(px, pz, toward.y() + 2, cell -> clear(traits(body.live(), cell)));
            });
        }

        /** Walked into a one-block step with room to rise over it: the way up without hopping in a tunnel. */
        private boolean bump(Player player, Location at) {
            return FakePlayer.bumped(player) && openAbove(at);
        }

        /**
         * Walking straight from here to the centre of {@code target} keeps the body's
         * centre over the floor of the steps up to {@code last}, with room around the
         * body the whole way, so the executor still knows which step it is on.
         */
        private boolean inSight(Pos target, int last, Location at) {
            return everyPoint(at, target, (px, pz) -> {
                Pos centre = new Pos((int) Math.floor(px), target.y(), (int) Math.floor(pz));
                return onSteps(centre, last) && has(traits(body.live(), centre.offset(0, -1, 0)), STANDABLE)
                    && corners(px, pz, target.y(), this::roomy);
            });
        }

        /** Each of the four cells under the corners of a body centred here, at level {@code y}. */
        private boolean corners(double px, double pz, int y, Predicate<Pos> test) {
            for (double cx : new double[] {px - HALF_WIDTH, px + HALF_WIDTH}) {
                for (double cz : new double[] {pz - HALF_WIDTH, pz + HALF_WIDTH}) {
                    if (!test.test(new Pos((int) Math.floor(cx), y, (int) Math.floor(cz)))) {
                        return false;
                    }
                }
            }
            return true;
        }

        private boolean onSteps(Pos cell, int last) {
            for (int i = index; i <= last; i++) {
                if (steps.get(i).allows(cell)) {
                    return true;
                }
            }
            return false;
        }

        private boolean roomy(Pos feet) {
            return clear(traits(body.live(), feet)) && clear(traits(body.live(), feet.offset(0, 1, 0)));
        }

        /** Clicking the lower half of a door opens the upper half too. */
        private boolean open(Player player, Pos cell) {
            FakePlayer.useOn(player, cell.block(player.getWorld()));
            boolean open = isOpen(body.live(), cell);
            if (open) {
                opened.add(cell);
            }
            return open;
        }

        /** Shuts each door or gate this route opened as soon as no part of the body is in its doorway. */
        private void closeBehind(Player player) {
            opened.removeIf(cell -> {
                BoundingBox doorway = new BoundingBox(cell.x(), cell.y(), cell.z(), cell.x() + 1, cell.y() + 2, cell.z() + 1);
                if (player.getBoundingBox().overlaps(doorway)) {
                    return false;
                }
                if (isOpen(body.live(), cell) && inReach(player, cell)) {
                    FakePlayer.useOn(player, cell.block(player.getWorld()));
                }
                return true;
            });
        }

        private boolean openAbove(Location at) {
            Pos feet = Pos.standing(at);
            int above = traits(body.live(), feet.offset(0, 2, 0));
            return has(above, PASSABLE) && !has(above, UNKNOWN);
        }

        private boolean missingFloor(BlockReader live, Step step, Pos floor) {
            int under = traits(live, floor);
            int feet = traits(live, step.to());
            return !has(under, STANDABLE) && !has(feet, CLIMBABLE | WATER);
        }
    }

    private static boolean settled(Player player) {
        return FakePlayer.grounded(player) || player.isInWater() || FakePlayer.climbing(player)
            || Boating.ridden(player) != null;
    }

    private static boolean rows(Step step) {
        return step != null && step.move() == Move.ROW;
    }

    /** Out of the boat, the body is only on a crossing at its start, to get in there. */
    private static boolean on(Step step, Pos feet, boolean aboard) {
        return rows(step) && !aboard ? feet.equals(step.from()) : step.allows(feet);
    }

    /** The route ends here or goes up or down next, so the body must stop at the centre of the block. */
    private static boolean needsCentre(Step next) {
        return next == null || !next.move().horizontal();
    }

    private static boolean climbs(Step step) {
        return step != null && (step.move() == Move.CLIMB_UP || step.move() == Move.CLIMB_DOWN);
    }

    /** Walking along the ground on one level, with no floor to place. */
    private static boolean plain(Step step) {
        return (step.move() == Move.TRAVERSE || step.move() == Move.DIAGONAL) && !step.places();
    }

    private static boolean clear(int traits) {
        return has(traits, PASSABLE) && !has(traits, WATER | HARMFUL | UNKNOWN | OPENABLE);
    }

    @FunctionalInterface
    private interface Point {
        boolean holds(double x, double z);
    }

    /** {@code point} holds at every {@link #SIGHT_STEP} along the straight line from the body to the centre of {@code target}. */
    private static boolean everyPoint(Location at, Pos target, Point point) {
        double x = target.x() + 0.5 - at.getX();
        double z = target.z() + 0.5 - at.getZ();
        int samples = (int) Math.ceil(Math.hypot(x, z) / SIGHT_STEP);
        for (int s = 1; s <= samples; s++) {
            if (!point.holds(at.getX() + x * s / samples, at.getZ() + z * s / samples)) {
                return false;
            }
        }
        return true;
    }

    private static double offCentre(Pos cell, Location at) {
        return Math.hypot(cell.x() + 0.5 - at.getX(), cell.z() + 0.5 - at.getZ());
    }

    /** How far the body is to one side of the line through the centres of a straight step's blocks. */
    private static double across(Step step, Location at) {
        Pos from = step.from();
        return Math.abs((at.getX() - from.x() - 0.5) * step.dz() - (at.getZ() - from.z() - 0.5) * step.dx());
    }

    /** How far past the centre of the step's first block the body is, along the step's direction. */
    private static double along(Step step, Location at) {
        Pos from = step.from();
        return (at.getX() - from.x() - 0.5) * step.dx() + (at.getZ() - from.z() - 0.5) * step.dz();
    }

    private static String name(BlockReader live, Pos cell) {
        return live.type(cell.x(), cell.y(), cell.z()).getKey().value();
    }

    private static boolean isOpen(BlockReader live, Pos cell) {
        return live.data(cell.x(), cell.y(), cell.z()) instanceof Openable door && door.isOpen();
    }

    private static int traits(BlockReader live, Pos cell) {
        return Traits.of(live.type(cell.x(), cell.y(), cell.z()));
    }

  /** Slow approach when a step runs beside a steep drop or lava. */
    /** In water, swimming up makes a descending route stall on the surface. */
    static boolean shouldJumpInWater(Step step, double bodyY, boolean wet) {
        if (!wet) {
            return false;
        }
        int feetY = (int) Math.floor(bodyY);
        return step.to().y() >= feetY;
    }

    static boolean sneakHold(Step step, boolean ledge, boolean grounded, Player player, boolean jump) {
        if (bridgeStep(step) && step.move() != Move.FALL && step.move() != Move.DOWNWARD) {
            return true;
        }
        if (ledge && sneakableMove(step.move())) {
            return true;
        }
        return !grounded && FakePlayer.climbing(player) && step.move().horizontal()
            && step.to().y() >= step.from().y() && !jump;
    }

    static boolean sneakableMove(Move move) {
        return move == Move.TRAVERSE || move == Move.DIAGONAL || move == Move.DOWNWARD;
    }

    static boolean bridgeStep(Step step) {
        return step.places() && (step.move() == Move.TRAVERSE || step.move() == Move.DIAGONAL);
    }

    static boolean bridgeSupportReady(BlockReader live, Step step) {
        if (!step.places()) {
            return true;
        }
        Pos floor = step.floor();
        if (floor == null) {
            return true;
        }
        return has(traits(live, floor), STANDABLE);
    }

    private boolean cautiousLedge(Step step, BlockReader live, Location at) {
        return switch (step.move()) {
            case TRAVERSE, DIAGONAL, DESCEND, FALL, DOWNWARD -> ledgeNear(step, live, at);
            default -> false;
        };
    }

    private boolean ledgeNear(Step step, BlockReader live, Location at) {
        for (Pos check : new Pos[] {step.from(), step.to()}) {
            if (chasmBesideCell(live, check, step)) {
                return true;
            }
        }
        return false;
    }

    private boolean chasmBesideCell(BlockReader live, Pos check, Step step) {
        int y = check.y();
        if (openDrop(live, check.x(), y, check.z()) >= CaveSafety.GUARD_DROP) {
            return true;
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int drop = openDrop(live, check.x() + d[0], y, check.z() + d[1]);
            if (drop >= CaveSafety.CHASM_SNEAK) {
                return true;
            }
            if (drop >= CaveSafety.SHEER_RIM && step.move() == Move.DIAGONAL) {
                return true;
            }
        }
        return lavaBeside(live, check.x(), y, check.z());
    }

    static boolean shaftHazard(BlockReader live, Pos feet) {
        return nearLethalRim(live, feet) || openDrop(live, feet.x(), feet.y(), feet.z()) >= CaveSafety.LETHAL_DROP;
    }

    static double lateralDrift(Step step, double x, double z) {
        double colX = step.from().x() + 0.5;
        double colZ = step.from().z() + 0.5;
        return Math.hypot(x - colX, z - colZ);
    }

    private static boolean nearLethalRim(BlockReader live, Pos feet) {
        int x = feet.x();
        int y = feet.y();
        int z = feet.z();
        if (openDrop(live, x, y, z) >= CaveSafety.SHEER_RIM) {
            return true;
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (openDrop(live, x + d[0], y, z + d[1]) >= CaveSafety.SHEER_RIM) {
                return true;
            }
        }
        return false;
    }

    private static int openDrop(BlockReader live, int x, int y, int z) {
        int depth = 0;
        for (int f = y - 1; f >= y - 16; f--) {
            int cell = traits(live, new Pos(x, f, z));
            if (has(cell, STANDABLE)) {
                return depth;
            }
            if (has(cell, WATER)) {
                return depth;
            }
            if (!has(cell, PASSABLE)) {
                return depth;
            }
            depth++;
        }
        return depth;
    }

    private static boolean lavaBeside(BlockReader live, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (has(traits(live, new Pos(x + dx, y + dy, z + dz)), LAVA | HARMFUL)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Vines and the like: passable, so a route walks into them, but pressing a key climbs. Ladders are not replaceable. */
    private static boolean solidGroundNearFeet(BlockReader live, Pos feetCell) {
        for (int dy = 1; dy <= 2; dy++) {
            int below = traits(live, feetCell.offset(0, -dy, 0));
            if (has(below, STANDABLE) && !vine(below)) {
                return true;
            }
        }
        return false;
    }

    private static boolean vine(BlockReader live, Pos cell) {
        return vine(traits(live, cell));
    }

    private static boolean vine(int traits) {
        return has(traits, CLIMBABLE) && has(traits, REPLACEABLE);
    }

    private static boolean vineOnStep(BlockReader live, Step step) {
        return vine(live, step.from()) || vine(live, step.to()) || vine(live, step.from().offset(0, 1, 0));
    }

    private static boolean inReach(Player player, Pos cell) {
        return player.getEyeLocation().distanceSquared(
            new Location(player.getWorld(), cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5))
            <= (Goal.REACH + 0.5) * (Goal.REACH + 0.5);
    }
}
