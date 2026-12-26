package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * A* over feet positions with typed {@link Move}s costed in game ticks, the way
 * Baritone does it. A search is bounded by time. When it runs out before the
 * goal, it returns a partial route: of the nodes that would be best under a few
 * different weightings of distance-left against cost-so-far, the first one that
 * got meaningfully far from the start. Cells of a previous route cost half, so a
 * replan does not flip between two routes that are nearly as good. Plain walking
 * in the route found is redrawn as straight as the ground allows.
 *
 * Each node also carries the air the body would have there and how long its head
 * has been under water, so a dive goes only as far as the body could still swim
 * back for air, and a partial route never ends with the head under.
 */
public final class Pathfinder {

    private static final double[] WEIGHTS = {1.5, 2, 2.5, 3, 4, 5, 10};
    private static final double MIN_PARTIAL = 5;
    private static final double FAVORED = 0.5;
    private static final double MIN_IMPROVEMENT = 0.01;
    private static final int MAX_NODES = 400_000;
    private static final int CLOCK_EVERY = 64;
    /** Keeps searching this many times longer while it has no partial route worth taking. */
    private static final int FAILURE_STRETCH = 4;

    /**
     * A feet position, in a boat or not, and with the head under for some number
     * of strokes or not: the same block is a different place to go on from in
     * each, since a body short of breath cannot go on as far as one that just breathed.
     */
    private static final Set<Pos> NO_FLOORS = Set.of();

    private static final class Node {
        final Pos pos;
        final boolean afloat;
        final double estimate;
        double cost = Double.POSITIVE_INFINITY;
        Node parent;
        Move move;
        double stepCost;
        boolean onPlaced;
        Set<Pos> bridgeFloors = NO_FLOORS;
        Set<Pos> pillarFloors = NO_FLOORS;
        double air;
        /** Ticks with the head under water since the last breath; zero while it breathes. */
        double under;

        Node(Pos pos, boolean afloat, double estimate) {
            this.pos = pos;
            this.afloat = afloat;
            this.estimate = estimate;
        }
    }

    /** A node as it was when queued; stale once a cheaper way to the node is found. */
    private record Queued(Node node, double score) implements Comparable<Queued> {
        @Override
        public int compareTo(Queued other) {
            return Double.compare(score, other.score);
        }
    }

    private final Terrain terrain;
    private final Kit kit;
    private final Goal goal;
    private final Set<Pos> favored;
    private final Moves moves;
    /** On foot, by how many strokes the head has been under; zero while it breathes. */
    private final List<Map<Long, Node>> nodes = new ArrayList<>();
    private final Map<Long, Node> boatNodes = new HashMap<>();
    private int created;
    private final PriorityQueue<Queued> open = new PriorityQueue<>();

    private Pathfinder(Terrain terrain, Kit kit, Goal goal, Set<Pos> favored) {
        this.terrain = terrain;
        this.kit = kit;
        this.goal = goal;
        this.favored = favored;
        this.moves = new Moves(terrain, kit);
    }

    /** Returns null when not a single move toward the goal is possible. */
    public static Path find(Terrain terrain, Kit kit, Pos start, Goal goal, Set<Pos> favored, long millis) {
        return new Pathfinder(terrain, kit, goal, favored).search(start, millis);
    }

    private Path search(Pos start, long millis) {
        long began = System.nanoTime();
        Node first = node(start, kit.aboard(), 0);
        first.cost = 0;
        first.air = kit.air();
        open.add(new Queued(first, first.estimate));
        Node[] best = new Node[WEIGHTS.length];
        double[] bestScore = new double[WEIGHTS.length];
        Arrays.fill(best, first);
        Arrays.fill(bestScore, first.estimate);
        int expanded = 0;
        while (!open.isEmpty() && created < MAX_NODES) {
            if (++expanded % CLOCK_EVERY == 0) {
                long spent = (System.nanoTime() - began) / 1_000_000;
                if (spent > millis * FAILURE_STRETCH || spent > millis && partial(start, best) != null) {
                    break;
                }
            }
            Queued queued = open.poll();
            Node current = queued.node();
            if (queued.score() > current.cost + current.estimate + MIN_IMPROVEMENT) {
                continue;
            }
            if (goal.reached(terrain.blocks(), current.pos)) {
                return trace(start, current, true);
            }
            for (int i = 0; i < WEIGHTS.length && current.under == 0; i++) {
                double score = current.estimate + current.cost / WEIGHTS[i];
                if (score < bestScore[i] - MIN_IMPROVEMENT) {
                    bestScore[i] = score;
                    best[i] = current;
                }
            }
            Pos p = current.pos;
            moves.expand(p.x(), p.y(), p.z(), current.onPlaced, current.afloat, current.bridgeFloors, current.pillarFloors,
                (move, x, y, z, stepCost, placed) -> offer(current, move, x, y, z, stepCost, placed));
        }
        Node partial = partial(start, best);
        if (partial == null) {
            partial = farthest(start, best);
        }
        return partial == first ? null : trace(start, partial, false);
    }

    private void offer(Node from, Move move, int x, int y, int z, double stepCost, boolean placed) {
        boolean submerged = has(terrain.traits(x, y + 1, z), WATER);
        // Of the step that takes the head under, only the last stroke is under: before it the body sinks with its eyes out.
        double held = from.under == 0 ? Math.min(stepCost, Costs.DIVE) : stepCost;
        double under = submerged ? from.under + held : 0;
        double air = submerged ? from.air - held : Math.min(Air.FULL, from.air + Air.REFILL * stepCost);
        if (submerged && !Air.canTurnBack(air, under)) {
            return;
        }
        Pos pos = new Pos(x, y, z);
        if (favored.contains(pos)) {
            stepCost *= FAVORED;
        }
        Node next = node(pos, move == Move.ROW, (int) Math.ceil(under / Costs.DIVE - MIN_IMPROVEMENT));
        double cost = from.cost + stepCost;
        if (cost < next.cost - MIN_IMPROVEMENT) {
            next.cost = cost;
            next.parent = from;
            next.move = move;
            next.stepCost = stepCost;
            next.onPlaced = placed;
            next.bridgeFloors = from.bridgeFloors;
            next.pillarFloors = from.pillarFloors;
            if (placed) {
                Pos floor = placedFloor(move, from.pos, pos);
                if (floor != null) {
                    if (move == Move.PILLAR) {
                        next.pillarFloors = withFloor(from.pillarFloors, floor);
                    } else {
                        next.bridgeFloors = withFloor(from.bridgeFloors, floor);
                    }
                }
            }
            next.air = air;
            next.under = under;
            open.add(new Queued(next, cost + next.estimate));
        }
    }

    private static Pos placedFloor(Move move, Pos from, Pos to) {
        return move == Move.PILLAR ? from : to.offset(0, -1, 0);
    }

    private static Set<Pos> withFloor(Set<Pos> base, Pos floor) {
        Set<Pos> floors = base.isEmpty() ? new HashSet<>() : new HashSet<>(base);
        floors.add(floor);
        return floors;
    }

    /** The first weighting's best node that is at least {@link #MIN_PARTIAL} blocks from the start. */
    private static Node partial(Pos start, Node[] best) {
        for (Node node : best) {
            if (node.pos.distanceSquared(start) > MIN_PARTIAL * MIN_PARTIAL) {
                return node;
            }
        }
        return null;
    }

    private static Node farthest(Pos start, Node[] best) {
        Node farthest = best[0];
        for (Node node : best) {
            if (node.pos.distanceSquared(start) > farthest.pos.distanceSquared(start)) {
                farthest = node;
            }
        }
        return farthest;
    }

    private Node node(Pos pos, boolean afloat, int strokes) {
        while (nodes.size() <= strokes) {
            nodes.add(new HashMap<>());
        }
        return (afloat ? boatNodes : nodes.get(strokes)).computeIfAbsent(pos.key(), key -> {
            created++;
            return new Node(pos, afloat, goal.estimate(pos));
        });
    }

    private Path trace(Pos start, Node end, boolean complete) {
        List<Step> steps = new ArrayList<>();
        for (Node node = end; node.parent != null; node = node.parent) {
            steps.add(new Step(node.move, node.parent.pos, node.pos, node.stepCost, node.onPlaced));
        }
        Collections.reverse(steps);
        return new Path(start, List.copyOf(new Straightener(moves).straighten(steps)), complete);
    }
}
