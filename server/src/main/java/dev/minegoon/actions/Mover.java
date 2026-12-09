package dev.minegoon.actions;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.lab.Trace;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.Traits;
import dev.minegoon.world.WorldView;
import dev.minegoon.world.path.Costs;
import dev.minegoon.world.path.Kit;
import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Path;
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
    /** A fall may take health down to this and no lower: half of it, so a drop never leaves the body weak. */
    private static final int KEEP_HEALTH = 10;

    private final Body body;
    private final Miner miner;
    private final Boating boating;
    private final PathExecutor executor;
    private Boatwright boatwright = Boatwright.NONE;
    /** Making a boat failed on this walk, so its routes go without one. */
    private volatile boolean boatless;

    public Mover(Body body, Miner miner, Placer placer) {
        this.body = body;
        this.miner = miner;
        this.boating = new Boating(body);
        this.executor = new PathExecutor(body, miner, placer, boating);
    }

    /** From now on a route may take a boat made on the way. */
    public void craftBoatsWith(Boatwright boatwright) {
        this.boatwright = boatwright;
    }

    /**
     * Returns false when the goal cannot be reached. A leg that ends no closer is a
     * setback; any number of legs is fine while they keep getting closer. A leg
     * that rows without a boat to hand waits for one to be made, or is planned
     * again without boats. The walk ends out of the boat.
     */
    public boolean walk(Goal goal, Checkpoint checkpoint) {
        executor.reopen();
        boatless = false;
        Lookahead ahead = new Lookahead(goal);
        Set<Pos> favored = Set.of();
        int setbacks = 0;
        Pos began = feet();
        double closest = goal.estimate(began);
        body.trace().event("walk", "from", Trace.at(began), "focus", Trace.at(goal.focus()), "estimate", closest);
        while (setbacks < MAX_SETBACKS) {
            surface(checkpoint);
            checkpoint.check();
            Pos start = settle();
            if (reached(goal, start)) {
                body.trace().event("walked", "reached", true, "at", Trace.at(start));
                ashore();
                return true;
            }
            Path path = ahead.take(start);
            if (path == null) {
                path = plan(start, goal, favored, body.main().call(() -> Boating.ridden(body.player()) != null));
            }
            if (path != null && rows(path) && !body.main().call(this::boatToHand)) {
                boatless = !boatwright.make() || !body.main().call(this::boatToHand);
                continue;
            }
            if (path != null) {
                Path walking = path;
                Runnable planNext = walking.complete() ? null
                    : () -> ahead.begin(walking.end(), cells(walking), endsAfloat(walking));
                if (!executor.follow(walking, checkpoint, planNext)) {
                    favored = cells(walking);
                }
            }
            double left = goal.estimate(feet());
            if (left < closest - PROGRESS) {
                closest = left;
                setbacks = 0;
            } else {
                setbacks++;
                body.trace().event("setback", "n", setbacks, "left", Math.round(left), "closest", Math.round(closest));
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
            body.trace().trouble("walk gave up", "at", Trace.at(end), "focus", Trace.at(goal.focus()),
                "ground", ground);
        }
        body.trace().event("walked", "reached", reached, "at", Trace.at(end));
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
            return !has(traits(live, under), PASSABLE) && has(traits(live, feet.offset(0, -2, 0)), STANDABLE);
        });
        return diggable && follow(new Step(Move.DOWNWARD, feet, under, Costs.fall(1), false)) && settle().y() < feet.y();
    }

    /** Jumps and puts a throwaway block underfoot. False when the helper ends up no higher. */
    public boolean pillar() {
        Pos feet = settle();
        return follow(new Step(Move.PILLAR, feet, feet.offset(0, 1, 0), Costs.JUMP + Costs.PLACE, true))
            && settle().y() > feet.y();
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

    private boolean reached(Goal goal, Pos feet) {
        return body.main().call(() -> goal.reached(body.live(), feet));
    }

    /**
     * A leg from {@code start}, in a boat there when {@code aboard}. It plans on
     * the breath the body has now, which is never more than it will have there.
     */
    private Path plan(Pos start, Goal goal, Set<Pos> favored, boolean aboard) {
        long began = System.nanoTime();
        Path path = route(start, goal, favored, aboard, SEARCH_MILLIS);
        if (path == null) {
            body.trace().event("route", "from", Trace.at(start), "found", false);
        } else {
            body.trace().event("route", "from", Trace.at(start), "found", true, "complete", path.complete(),
                "cost", Math.round(path.cost()), "millis", (System.nanoTime() - began) / 1_000_000,
                "cells", cells(path.steps()));
        }
        return path;
    }

    /**
     * One leg of route toward {@code goal} from {@code start}, in a boat there
     * when {@code aboard}, by the same search a walk uses, with the helper's own
     * tools and blocks, without moving. Null when not one move is possible.
     * Worker thread.
     */
    public Path route(Pos start, Goal goal, Set<Pos> favored, boolean aboard, long millis) {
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
            double boat = gentle || boatless ? Kit.NO_BOAT : Boating.carried(player) ? 0 : boatwright.ticks(player);
            Kit kit = new Kit(gentle ? 0 : Placer.throwaways(player),
                !gentle && player.getInventory().contains(Material.WATER_BUCKET), true, boat, aboard,
                player.getRemainingAir(), gentle ? 0 : Math.max(0, (int) player.getHealth() - KEEP_HEALTH));
            return new Means(Digging.of(player, body.policy()), kit);
        });
        return Pathfinder.find(executor.untrusting(Terrain.of(view, executor.closing(means.digging()))), means.kit(), start, goal, favored,
            millis);
    }

    /** The step ends of a route, flattened to x, y, z, ... for the trace. */
    private static int[] cells(List<Step> steps) {
        int[] cells = new int[steps.size() * 3];
        for (int i = 0; i < steps.size(); i++) {
            Pos to = steps.get(i).to();
            cells[3 * i] = to.x();
            cells[3 * i + 1] = to.y();
            cells[3 * i + 2] = to.z();
        }
        return cells;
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
        int floor = traits(live, feet.offset(0, -1, 0));
        boolean wet = has(traits(live, feet), WATER);
        return (has(floor, STANDABLE) || wet) && !has(traits(live, feet.offset(0, 1, 0)), WATER);
    }

    private static int traits(BlockReader live, Pos cell) {
        return Traits.of(live.type(cell.x(), cell.y(), cell.z()));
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
            this.from = from;
            this.next = CompletableFuture.supplyAsync(() -> plan(from, goal, favored, aboard),
                task -> Thread.ofVirtual().start(task));
        }

        /** The leg planned from {@code at}, or null when none was planned from there. */
        Path take(Pos at) {
            CompletableFuture<Path> planned = next;
            next = null;
            if (planned == null || !at.equals(from)) {
                return null;
            }
            try {
                return planned.join();
            } catch (CompletionException e) {
                return null;
            }
        }
    }
}
