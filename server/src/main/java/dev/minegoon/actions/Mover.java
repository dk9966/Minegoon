package dev.minegoon.actions;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.trips.Tunneler;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.LedgeGuard;
import dev.minegoon.world.Pos;
import dev.minegoon.world.VoidEdge;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.Traits;
import dev.minegoon.world.WorldView;
import dev.minegoon.world.path.Costs;
import dev.minegoon.world.path.Kit;
import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Path;
import dev.minegoon.world.path.PillarPolicy;
import dev.minegoon.world.path.Pathfinder;
import dev.minegoon.world.path.Step;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;

/**
 * Takes the helper places on its own legs. A walk is planned in legs of about
 * {@link #LEG} blocks on snapshots of the world and driven by the
 * {@link PathExecutor}. The next leg is planned while the current one is still
 * being walked, so a long trek does not pause at each leg's end. A leg that
 * fails is planned again from wherever the body stopped, preferring the cells
 * of the route it was on.
 */
public final class Mover {

    private static final int SAFE_FALL = 3;

    private static final Logger LOG = Logger.getLogger("Minegoon");
    private static final long SEARCH_MILLIS = 500;
    private static final int LEG = 80;
    private static final int MARGIN = 20;
    /** Legs in a row that may end no closer before the walk gives up. */
    private static final int MAX_SETBACKS = 4;
    /** A leg must bring the goal at least this many ticks closer to count as progress. */
    private static final double PROGRESS = Costs.SPRINT;
    private static final int SETTLE_TICKS = 100;
    /** Enough to swim the longest way to air there is, with time to dig through a roof. */
    private static final int SURFACE_TICKS = 200;

    private final Body body;
    private final Miner miner;
    private final Placer placer;
    private final Boating boating;
    private final PathExecutor executor;
    private Tunneler tunneler;
    private Boatwright boatwright = Boatwright.NONE;
    /** Making a boat failed on this walk, so its routes go without one. */
    private volatile boolean boatless;
    /** {@link dev.minegoon.trips.Gatherer} local trips: no boat craft or ROW detours. */
    private volatile boolean forbidBoatCrossing;
    /** A pillar step stalled; replan without pillars for the rest of this walk. */
    private boolean avoidPillar;
    private int controlledPillarMisses;
    /** {@link dev.minegoon.trips.Gatherer} stone runs: routes must not dig through rock. */
    private boolean fragileStoneGatherWalk;
    private Set<Material> reservedPlaceMaterials = Set.of();
    private final RouteMemory routeMemory = new RouteMemory();

    public Mover(Body body, Miner miner, Placer placer) {
        this.body = body;
        this.miner = miner;
        this.placer = placer;
        this.boating = new Boating(body);
        this.executor = new PathExecutor(body, miner, placer, boating);
        executor.bindRouteMemory(routeMemory);
    }

    public void clearRouteMemory() {
        routeMemory.clear();
        avoidPillar = false;
        controlledPillarMisses = 0;
    }

    public void setCrafter(Crafter crafter) {
        executor.bindCrafter(crafter);
    }

    /** Clears pillar-avoid after stock is back, for deliberate 1×1 climbs. */
    public void clearPlacementPillarAvoid() {
        avoidPillar = false;
        routeMemory.setAvoidPillar(false);
        controlledPillarMisses = 0;
    }

    /** Pillars are off for this skill after a pillar step failed on the way. */
    public boolean avoidingPillars() {
        return avoidPillar || routeMemory.avoidPillar();
    }

  /** While true, {@link #walk} uses gentle break rules so a wooden pick is not spent clearing paths. */
    public void setFragileStoneGatherWalk(boolean fragileStoneGatherWalk) {
        this.fragileStoneGatherWalk = fragileStoneGatherWalk;
    }

    /** Blocks gathered on this trip are not spent on bridges or pillars. */
    public void setReservedPlaceMaterials(Set<Material> reserved) {
        reservedPlaceMaterials = reserved == null || reserved.isEmpty() ? Set.of() : Set.copyOf(reserved);
        placer.setReservedFromRoutes(reservedPlaceMaterials);
    }

    public void mergeReservedPlaceMaterials(Set<Material> extra) {
        if (extra == null || extra.isEmpty()) {
            return;
        }
        Set<Material> merged = new HashSet<>(reservedPlaceMaterials);
        merged.addAll(extra);
        setReservedPlaceMaterials(merged);
    }

    public Set<Material> reservedPlaceMaterials() {
        return reservedPlaceMaterials;
    }

    /** From now on a route may take a boat made on the way. */
    public void craftBoatsWith(Boatwright boatwright) {
        this.boatwright = boatwright;
    }

    public void setForbidBoatCrossing(boolean forbid) {
        this.forbidBoatCrossing = forbid;
    }

    public boolean forbidBoatCrossing() {
        return forbidBoatCrossing;
    }

  /** Optional tunnel digger for emergency upward egress when a walk stalls. */
    public void setTunneler(Tunneler tunneler) {
        this.tunneler = tunneler;
    }

    /**
     * Returns false when the goal cannot be reached. A leg that ends no closer is a
     * setback; any number of legs is fine while they keep getting closer. A leg
     * that rows without a boat to hand waits for one to be made, or is planned
     * again without boats. The walk ends out of the boat.
     */
    public boolean walk(Goal goal, Checkpoint checkpoint) {
        return walkLegs(goal, checkpoint);
    }

    private boolean walkLegs(Goal goal, Checkpoint checkpoint) {
        boatless = false;
        avoidPillar = routeMemory.avoidPillar();
        Lookahead ahead = new Lookahead(goal);
        Set<Pos> favored = Set.of();
        int setbacks = 0;
        double closest = goal.estimate(feet());
        long walkDeadline = System.currentTimeMillis() + WalkBudget.DEFAULT_WALK_MS;
        Pos paceCenter = settle();
        long lastPaceEscape = System.currentTimeMillis();
        if (reached(goal, paceCenter)) {
            ashore();
            return true;
        }
        while (setbacks < MAX_SETBACKS) {
            long now = System.currentTimeMillis();
            if (now > walkDeadline) {
                LOG.info(body.helper().name() + " walk: time budget at " + settle() + " going to " + goal.focus());
                ashore();
                return reached(goal, settle());
            }
            Pos here = settle();
            if (here.distanceSquared(paceCenter) > WalkBudget.POCKET_RADIUS_SQ) {
                paceCenter = here;
                lastPaceEscape = now;
            } else if (now - lastPaceEscape >= WalkBudget.POCKET_STALL_MS) {
                LOG.info(body.helper().name() + " walk: pacing budget at " + here + " going to " + goal.focus());
                ashore();
                return reached(goal, settle());
            }
            Pos start = settle();
            if (reached(goal, start)) {
                ashore();
                return true;
            }
            surface(checkpoint);
            checkpoint.check();
            start = settle();
            if (reached(goal, start)) {
                ashore();
                return true;
            }
            Path path = ahead.take(start);
            if (path == null) {
                path = plan(start, goal, favored, body.main().call(() -> Boating.ridden(body.player()) != null));
            } else if (pathUsesBlockedPillars(path)) {
                path = plan(start, goal, favored, body.main().call(() -> Boating.ridden(body.player()) != null));
            }
            if (path != null && rows(path) && !body.main().call(this::boatToHand)) {
                if (forbidBoatCrossing) {
                    boatless = true;
                } else {
                    boatless = !boatwright.make() || !body.main().call(this::boatToHand);
                }
                continue;
            }
            if (path != null) {
                Path walking = path;
                boolean hadPillar = walking.steps().stream().anyMatch(step -> step.move() == Move.PILLAR);
                Runnable planNext = walking.complete() ? null
                    : () -> ahead.begin(walking.end(), cells(walking), endsAfloat(walking));
                if (!executor.follow(walking, checkpoint, planNext)) {
                    if (hadPillar || executor.pillarsBlockedForWalk()) {
                        avoidPillar = true;
                        routeMemory.setAvoidPillar(true);
                        ahead.invalidate();
                    }
                    favored = cells(walking);
                }
            }
            double left = goal.estimate(feet());
            if (left < closest - PROGRESS) {
                closest = left;
                setbacks = 0;
                paceCenter = here;
                lastPaceEscape = now;
            } else {
                if (recoverFromStall(goal, checkpoint, setbacks)) {
                    setbacks = 0;
                    closest = Math.min(closest, goal.estimate(feet()));
                    continue;
                }
                if (escapeWaterStall(goal, checkpoint)) {
                    setbacks = 0;
                    closest = Math.min(closest, goal.estimate(feet()));
                    continue;
                }
                setbacks++;
            }
        }
        ashore();
        Pos end = settle();
        boolean reached = reached(goal, end);
        if (!reached) {
            String ground = body.main().call(() -> {
                BlockReader live = body.live();
                return live.type(end.x(), end.y(), end.z()) + " over " + live.type(end.x(), end.y() - 1, end.z());
            });
            LOG.info(body.helper().name() + " walk: no closer after " + MAX_SETBACKS + " legs, at " + end
                + " in " + ground + " going to " + goal.focus());
        }
        return reached;
    }

    /** One step to a neighbouring cell, digging what is in the way. False if it is not safe to stand there. */
    public boolean stepTo(Pos to) {
        Pos from = settle();
        int rise = to.y() - from.y();
        if (Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z()) != 1 || Math.abs(rise) > 1
            || !body.main().call(() -> safeToStand(body.live(), to))) {
            return false;
        }
        Move move = rise == 0 ? Move.TRAVERSE : rise > 0 ? Move.ASCEND : Move.DESCEND;
        return follow(new Step(move, from, to, Costs.WALK, false)) && feet().equals(to);
    }

    /**
     * Digs out the block underfoot and drops onto the one below it, the way off
     * a pillar with a fall on every side. False when there is no ground to land
     * on, or the helper ends up no lower.
     */
    public boolean digDown() {
        Pos feet = settle();
        Pos under = feet.offset(0, -1, 0);
        boolean diggable = body.main().call(() -> {
            BlockReader live = body.live();
            if (has(traits(live, under), PASSABLE)) {
                return false;
            }
            Pos land = feet.offset(0, -2, 0);
            if (!has(traits(live, land), STANDABLE)) {
                return false;
            }
            return dev.minegoon.world.FallProbe.openFallBelow(live, land.x(), land.y(), land.z()) <= SAFE_FALL;
        });
        return diggable && follow(new Step(Move.DOWNWARD, feet, under, Costs.fall(1), false)) && settle().y() < feet.y();
    }

    /** Jumps and puts a throwaway block underfoot. False when the helper ends up no higher. */
    public boolean pillar() {
        return attemptPillar(true);
    }

    /**
     * One jump-place for {@link dev.minegoon.trips.VerticalPillarAscent}: does not
     * permanently disable pillars after a single transient miss while blocks remain.
     */
    public boolean pillarStep() {
        if (avoidingPillars()) {
            int blocks = body.main()
                .call(() -> BuildingBlocks.countInInventory(body.player(), reservedPlaceMaterials));
            if (blocks >= PillarPolicy.MIN_PLACE_BLOCKS) {
                clearPlacementPillarAvoid();
            } else {
                LOG.info("pillarStep: avoiding (no place blocks)");
                return false;
            }
        }
        return attemptPillar(false);
    }

    private boolean attemptPillar(boolean walkPillar) {
        if (walkPillar && avoidingPillars()) {
            return false;
        }
        Pos feet = settle();
        String notReady = body.main().call(() -> pillarNotReadyReason(walkPillar, feet));
        if (notReady != null) {
            if (!walkPillar) {
                LOG.info("pillarStep: " + notReady);
            }
            return false;
        }
        boolean followed = follow(new Step(Move.PILLAR, feet, feet.offset(0, 1, 0), Costs.JUMP + Costs.PLACE, true));
        if (!followed) {
            if (!walkPillar) {
                LOG.info("pillarStep: followFailed at " + feet);
            }
            noteControlledPillarMiss(walkPillar);
            return false;
        }
        boolean rose = settle().y() > feet.y();
        if (!rose) {
            if (!walkPillar) {
                LOG.info("pillarStep: didNotRise at " + feet);
            }
            noteControlledPillarMiss(walkPillar);
        } else {
            controlledPillarMisses = 0;
        }
        return rose;
    }

    private String pillarNotReadyReason(boolean walkPillar, Pos feet) {
        if (walkPillar && avoidingPillars()) {
            return "avoiding";
        }
        if (VoidEdge.exposed(body.live(), body.world(), feet)) {
            return "voidEdge";
        }
        Player player = body.player();
        Pos underfoot = feet.offset(0, -1, 0);
        boolean standable = has(traits(body.live(), underfoot), STANDABLE);
        if (!standable) {
            return "notStandable";
        }
        if (!EmergencyPillar.canAttempt(player, reservedPlaceMaterials, avoidingPillars(), standable)) {
            if (BuildingBlocks.countInInventory(player, reservedPlaceMaterials) < PillarPolicy.MIN_PLACE_BLOCKS) {
                lockPillarAvoid();
                return "noBlocks";
            }
            return "notStandable";
        }
        return null;
    }

    private void noteControlledPillarMiss(boolean walkPillar) {
        int blocks = body.main()
            .call(() -> BuildingBlocks.countInInventory(body.player(), reservedPlaceMaterials));
        if (walkPillar || PillarAvoidPolicy.lockAfterControlledMiss(++controlledPillarMisses, blocks)) {
            lockPillarAvoid();
        }
    }

    private void lockPillarAvoid() {
        routeMemory.setAvoidPillar(true);
        avoidPillar = true;
    }

    public Pos feet() {
        return body.main().call(() -> located(body.player()));
    }

    /**
     * The feet block. A body bobbing just under the surface counts as swimming at
     * it, and one in a boat is where the boat floats. Main thread.
     */
    private Pos located(Player player) {
        Boat boat = Boating.ridden(player);
        if (boat != null) {
            return Boating.cell(boat);
        }
        BlockReader live = body.live();
        if (!player.isInWater()) {
            return Footing.of(player, live);
        }
        Pos feet = Pos.standing(player.getLocation());
        Pos above = feet.offset(0, 1, 0);
        int over = traits(live, above.offset(0, 1, 0));
        boolean bobbing = has(traits(live, feet), WATER) && has(traits(live, above), WATER)
            && has(over, PASSABLE) && !has(over, WATER);
        return bobbing ? above : feet;
    }

    /** Waits for the body to come to rest on ground, in water, on a ladder or in a boat, falling the way anyone falls. */
    public Pos settle() {
        for (int tick = 0; tick < SETTLE_TICKS; tick++) {
            Pos feet = body.main().tick(() -> {
                Player player = body.player();
                boolean settled = FakePlayer.grounded(player) || player.isInWater() || FakePlayer.climbing(player)
                    || Boating.ridden(player) != null;
                return settled ? located(player) : null;
            });
            if (feet != null) {
                return feet;
            }
        }
        return feet();
    }

    private boolean follow(Step step) {
        return executor.follow(new Path(step.from(), List.of(step), true), Checkpoint.NONE, null);
    }

    public boolean lastRouteLiquidBehind() {
        return executor.lastFailureLiquidBehind();
    }

    private boolean reached(Goal goal, Pos feet) {
        return body.main().call(() -> goal.reached(body.live(), feet));
    }

    /**
     * Local recovery before counting a no-progress leg: emergency upward dig,
     * pillar, step back, or a single block down when boxed in.
     */
    private boolean escapeWaterStall(Goal goal, Checkpoint checkpoint) {
        if (!body.main().call(() -> body.player().isInWater() || body.player().isUnderWater())) {
            return false;
        }
        surface(checkpoint);
        Pos feet = settle();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            for (int dy = 0; dy <= 2; dy++) {
                Pos tryFeet = feet.offset(d[0], dy, d[1]);
                if (body.main().call(() -> safeToStand(body.live(), tryFeet))
                    && !has(traits(body.live(), tryFeet), WATER)) {
                    if (stepTo(tryFeet)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean recoverFromStall(Goal goal, Checkpoint checkpoint, int setbacks) {
        checkpoint.check();
        if (tunneler != null && tunneler.armed() && goal.focus().y() > feet().y() + 2) {
            int target = Math.min(goal.focus().y(), feet().y() + (setbacks >= MAX_SETBACKS - 2 ? 24 : 12));
            if (tunneler.up(target, 12, checkpoint)) {
                return true;
            }
        }
        Pos before = feet();
        if (goal.allowPillar() && !avoidingPillars() && goal.focus().y() > before.y() + 1 && pillar()
            && feet().y() > before.y()) {
            return true;
        }
        if (digDown() && feet().y() < before.y()) {
            return true;
        }
        int[][] back = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : back) {
            Pos away = before.offset(d[0], 0, d[1]);
            if (stepTo(away) && !away.equals(before)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A leg from {@code start}, in a boat there when {@code aboard}. It plans on
     * the breath the body has now, which is never more than it will have there.
     */
    private Path plan(Pos start, Goal goal, Set<Pos> favored, boolean aboard) {
        World world = body.main().call(body::world);
        Pos focus = clamp(start, goal.focus());
        WorldView view = WorldView.capture(body.main(), world,
            Math.min(start.x(), focus.x()) - MARGIN, Math.min(start.z(), focus.z()) - MARGIN,
            Math.max(start.x(), focus.x()) + MARGIN, Math.max(start.z(), focus.z()) + MARGIN);
        record Means(Digging digging, Kit kit) {
        }
        Means means = body.main().call(() -> {
            Player player = body.player();
            boolean gentle = body.policy().isGentle();
            double boat = gentle || boatless || forbidBoatCrossing ? Kit.NO_BOAT
                : Boating.carried(player) ? 0 : boatwright.ticks(player);
            int blocks = gentle ? 0 : BuildingBlocks.countInInventory(player, reservedPlaceMaterials);
            boolean avoiding = avoidPillar || routeMemory.avoidPillar() || executor.pillarsBlockedForWalk();
            boolean pillars = PillarPolicy.allowPillars(blocks, goal.allowPillar(), avoiding);
            Kit kit = new Kit(blocks,
                !gentle && player.getInventory().contains(Material.WATER_BUCKET), true, boat, aboard,
                player.getRemainingAir(), pillars);
            return new Means(Digging.of(player, body.policy(), fragileStoneGatherWalk), kit);
        });
        return Pathfinder.find(executor.untrusting(Terrain.of(view, executor.closing(means.digging()))), means.kit(), start, goal, favored,
            SEARCH_MILLIS);
    }

    private static Pos clamp(Pos start, Pos focus) {
        int dx = focus.x() - start.x();
        int dz = focus.z() - start.z();
        double distance = Math.hypot(dx, dz);
        if (distance <= LEG) {
            return focus;
        }
        double scale = LEG / distance;
        return new Pos(start.x() + (int) (dx * scale), focus.y(), start.z() + (int) (dz * scale));
    }

    private static Set<Pos> cells(Path path) {
        Set<Pos> cells = new HashSet<>();
        path.steps().forEach(step -> cells.add(step.to()));
        return cells;
    }

    private static boolean rows(Path path) {
        return path.steps().stream().anyMatch(step -> step.move() == Move.ROW);
    }

    private static boolean endsAfloat(Path path) {
        return !path.steps().isEmpty() && path.steps().getLast().move() == Move.ROW;
    }

    /** Main thread. */
    private boolean boatToHand() {
        Player player = body.player();
        return Boating.carried(player) || Boating.ridden(player) != null;
    }

    private void ashore() {
        if (body.main().call(() -> Boating.ridden(body.player()) != null)) {
            boating.land(null);
        }
    }

    /**
     * Swims to the nearest air while the eyes are under water, since no route
     * starts with the head under. With no air in reach it rises, digging out a
     * block over the head if one is there.
     */
    private void surface(Checkpoint checkpoint) {
        for (int tick = 0; tick < SURFACE_TICKS && body.main().call(() -> body.player().isUnderWater()); tick++) {
            checkpoint.check();
            Pos roof = body.main().tick(() -> {
                Player player = body.player();
                List<Pos> way = Surfacing.way(player);
                body.helper().drive(Surfacing.along(player, way));
                Pos above = Pos.standing(player.getLocation()).offset(0, 2, 0);
                return way == null && !has(traits(body.live(), above), PASSABLE) ? above : null;
            });
            if (roof != null && !miner.mine(roof, true).confirmed()) {
                return;
            }
        }
    }

    /** Ground or deep water to stand in, with the head out of the water. */
    private static boolean safeToStand(BlockReader live, Pos feet) {
        Material at = live.type(feet.x(), feet.y(), feet.z());
        Material under = live.type(feet.x(), feet.y() - 1, feet.z());
        if (at == Material.LAVA || under == Material.LAVA || Blocks.harmful(at) || Blocks.harmful(under)) {
            return false;
        }
        if (LedgeGuard.steepDrop(live, feet)) {
            return false;
        }
        int floor = traits(live, feet.offset(0, -1, 0));
        boolean wet = has(traits(live, feet), WATER);
        return (has(floor, STANDABLE) || wet) && !has(traits(live, feet.offset(0, 1, 0)), WATER);
    }

    private static int traits(BlockReader live, Pos cell) {
        return Traits.of(live.type(cell.x(), cell.y(), cell.z()));
    }

    private boolean pathUsesBlockedPillars(Path path) {
        if (path == null || !avoidingPillars()) {
            return false;
        }
        return path.steps().stream().anyMatch(step -> step.move() == Move.PILLAR);
    }

    /** The next leg, planned on its own thread while this one is walked. */
    private final class Lookahead {
        private final Goal goal;
        private Pos from;
        private CompletableFuture<Path> next;

        Lookahead(Goal goal) {
            this.goal = goal;
        }

        void begin(Pos from, Set<Pos> favored, boolean aboard) {
            if (avoidingPillars()) {
                return;
            }
            this.from = from;
            this.next = CompletableFuture.supplyAsync(() -> plan(from, goal, favored, aboard),
                task -> Thread.ofVirtual().start(task));
        }

        void invalidate() {
            if (next != null) {
                next.cancel(true);
                next = null;
            }
        }

        /** The leg planned from {@code at}, or null when none was planned from there. */
        Path take(Pos at) {
            CompletableFuture<Path> planned = next;
            next = null;
            if (planned == null || !at.equals(from)) {
                return null;
            }
            try {
                Path path = planned.join();
                if (pathUsesBlockedPillars(path)) {
                    return null;
                }
                return path;
            } catch (CompletionException e) {
                return null;
            }
        }
    }
}
