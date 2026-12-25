package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.CLIMBABLE;
import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LOOSE;
import static dev.minegoon.world.Traits.OPENABLE;
import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.REPLACEABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.Traits.UNKNOWN;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.world.Clearance;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import java.util.Set;

/**
 * Every move the body can make from one feet position, and what each costs.
 * Two rules hold for all of them: only a dive takes the head under water, and
 * the {@link Pathfinder} holds dives to the breath the body has; and the body
 * never goes into lava, fire, or anything else that hurts.
 */
final class Moves {

    static final int SAFE_DROP = 3;
    static final int BUCKET_DROP = 20;
    private static final int WATER_DROP = 40;
    private static final int LONGEST_JUMP = 4;
    private static final double INF = Clearance.IMPOSSIBLE;
    private static final int[][] STRAIGHT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAGONALS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    /** Takes each move found; {@code placed} says the move puts a block under the feet it ends at. */
    @FunctionalInterface
    interface Sink {
        void offer(Move move, int x, int y, int z, double cost, boolean placed);
    }

    private final Terrain terrain;
    private final Kit kit;
    private final double run;

    Moves(Terrain terrain, Kit kit) {
        this.terrain = terrain;
        this.kit = kit;
        this.run = kit.sprint() ? Costs.SPRINT : Costs.WALK;
    }

    /**
     * {@code onPlaced}: the block under these feet is one the route itself put down.
     * {@code afloat}: the body sits in a boat here, so it rows on, or gets out and
     * goes on by any other move.
     */
    void expand(int x, int y, int z, boolean onPlaced, boolean afloat, Set<Pos> bridgeFloors, Set<Pos> pillarFloors,
                Sink sink) {
        int here = traits(x, y, z);
        boolean grounded = onPlaced || footing(x, y, z, bridgeFloors, pillarFloors);
        boolean swimming = has(here, WATER) && !grounded;
        boolean climbing = has(here, CLIMBABLE);
        if (!grounded && !swimming && !climbing) {
            return;
        }
        if (afloat) {
            row(x, y, z, sink);
            Sink ashore = sink;
            sink = (move, nx, ny, nz, cost, placed) -> ashore.offer(move, nx, ny, nz, cost + Costs.LAND, placed);
        } else if (!climbing) {
            board(x, y, z, sink);
        }
        boolean wading = has(here, WATER);
        if (wading) {
            dive(x, y, z, sink);
        }
        for (int[] d : STRAIGHT) {
            traverse(x, y, z, d[0], d[1], grounded, wading, sink);
            ascend(x, y, z, d[0], d[1], grounded, wading, sink);
            if (grounded) {
                descend(x, y, z, d[0], d[1], sink);
                if (!wading) {
                    parkour(x, y, z, d[0], d[1], sink);
                }
            }
        }
        if (grounded && !wading) {
            for (int[] d : DIAGONALS) {
                diagonal(x, y, z, d[0], d[1], sink);
            }
        }
        up(x, y, z, here, grounded, bridgeFloors, pillarFloors, sink);
        if (!onPlaced) {
            down(x, y, z, here, grounded, sink);
        }
    }

    /** Walks, wades, or swims one block; bridges a missing floor with a placed block. */
    private void traverse(int x, int y, int z, int dx, int dz, boolean grounded, boolean wading, Sink sink) {
        int nx = x + dx;
        int nz = z + dz;
        double clear = open(nx, y, nz) + head(nx, y + 1, nz);
        if (clear == INF) {
            return;
        }
        int destFeet = traits(nx, y, nz);
        boolean wet = wading || has(destFeet, WATER);
        // A vine with nothing solid under it is not a floor. Walking into one climbs, and the step never finishes.
        if (firmWalkFloor(nx, y - 1, nz)) {
            if (wet ? !CaveSafety.mayWadeAt(terrain, nx, y, nz) : !CaveSafety.mayStandAt(terrain, nx, y, nz)) {
                return;
            }
            double move = wet ? Costs.WATER : clear > 0 ? Costs.WALK : run;
            sink.offer(Move.TRAVERSE, nx, y, nz, move + clear, false);
        } else if (has(destFeet, WATER) && CaveSafety.mayWadeAt(terrain, nx, y, nz)) {
            sink.offer(Move.SWIM, nx, y, nz, Costs.WATER + clear, false);
        } else if (grounded && placeable(nx, y - 1, nz) && !climbableWithoutSolidGround(nx, y - 1, nz)) {
            sink.offer(Move.TRAVERSE, nx, y, nz, Costs.WALK + Costs.PLACE + clear, true);
        }
    }

    /** Jumps onto the next column one up, placing the block to land on if there is room for one. */
    private void ascend(int x, int y, int z, int dx, int dz, boolean grounded, boolean wading, Sink sink) {
        int nx = x + dx;
        int nz = z + dz;
        double clear = open(x, y + 2, z) + open(nx, y + 1, nz) + head(nx, y + 2, nz);
        if (clear == INF) {
            return;
        }
        double place = 0;
        if (!firmWalkFloor(nx, y, nz)) {
            if (!grounded || !placeable(nx, y, nz) || !firmWalkFloor(nx, y - 1, nz)) {
                return;
            }
            place = Costs.PLACE;
        }
        int landY = y + 1;
        if (!CaveSafety.mayStandAt(terrain, nx, landY, nz)) {
            return;
        }
        double move = wading ? Costs.WATER + Costs.JUMP : Math.max(Costs.JUMP, Costs.WALK) + Costs.JUMP_PENALTY;
        sink.offer(Move.ASCEND, nx, landY, nz, move + place + clear, place > 0);
    }

    /**
     * Walks off one block down, or drops further: up to {@link #SAFE_DROP} blocks onto
     * ground, any height into water, and up to {@link #BUCKET_DROP} with a bucket to land in.
     */
    private void descend(int x, int y, int z, int dx, int dz, Sink sink) {
        int nx = x + dx;
        int nz = z + dz;
        double clear = open(nx, y + 1, nz) + head(nx, y, nz);
        if (clear == INF) {
            return;
        }
        if (standable(nx, y - 2, nz) && CaveSafety.firmFeet(terrain, nx, y - 1, nz)) {
            double feet = open(nx, y - 1, nz);
            if (feet != INF) {
                double move = Costs.WALK_OFF_EDGE + Math.max(Costs.fall(1), Costs.CENTER_AFTER_FALL);
                double penalty = CaveSafety.stepPenalty(terrain, nx, y - 1, nz);
                if (!Double.isInfinite(penalty)) {
                    sink.offer(Move.DESCEND, nx, y - 1, nz, move + clear + feet + penalty, false);
                }
            }
            return;
        }
        if (CaveSafety.lethalShaftNear(terrain, nx, y, nz) || CaveSafety.standingInWater(terrain, nx, y, nz)) {
            return;
        }
        for (int f = y - 1; y - f <= WATER_DROP; f--) {
            int cell = traits(nx, f, nz);
            int drop = y - f;
            if (has(cell, WATER)) {
                if (CaveSafety.lethalShaftNear(terrain, nx, f, nz)) {
                    return;
                }
                sink.offer(Move.FALL, nx, f, nz, Costs.WALK_OFF_EDGE + Costs.fall(drop) + clear, false);
                return;
            }
            if (!has(cell, PASSABLE)) {
                return;
            }
            if (standable(nx, f - 1, nz)) {
                if (!CaveSafety.allowedFall(terrain, drop, kit.bucket(), nx, f, nz)) {
                    return;
                }
                double penalty = CaveSafety.stepPenalty(terrain, nx, f, nz);
                if (Double.isInfinite(penalty)) {
                    return;
                }
                double move = Costs.WALK_OFF_EDGE + Costs.fall(drop) + Costs.CENTER_AFTER_FALL;
                sink.offer(Move.FALL, nx, f, nz, move + clear + penalty, false);
                return;
            }
        }
    }

    /**
     * A running jump over one to three missing blocks, landing level, or one
     * block up over one or two. Only over gaps the body would survive falling into.
     */
    private void parkour(int x, int y, int z, int dx, int dz, Sink sink) {
        int gx = x + dx;
        int gz = z + dz;
        if (!clear(x, y + 2, z) || standable(gx, y - 1, gz) || !overGap(gx, y, gz)
            || !clear(gx, y, gz) || !clear(gx, y + 1, gz) || !clear(gx, y + 2, gz)) {
            return;
        }
        for (int distance = 2; distance <= LONGEST_JUMP; distance++) {
            int gap = distance - 1;
            if (gap > 1 && !kit.sprint()) {
                return;
            }
            int lx = x + dx * distance;
            int lz = z + dz * distance;
            double cost = Costs.SPRINT * distance + Costs.JUMP_PENALTY;
            if (standable(lx, y, lz)) {
                if (gap <= 2 && clear(lx, y + 1, lz) && clear(lx, y + 2, lz)
                    && CaveSafety.mayStandAt(terrain, lx, y + 1, lz)) {
                    sink.offer(Move.PARKOUR, lx, y + 1, lz, cost + Costs.JUMP, false);
                }
                return;
            }
            if (!clear(lx, y, lz) || !clear(lx, y + 1, lz) || !clear(lx, y + 2, lz)) {
                return;
            }
            if (standable(lx, y - 1, lz) && CaveSafety.mayStandAt(terrain, lx, y, lz)) {
                sink.offer(Move.PARKOUR, lx, y, lz, cost, false);
                return;
            }
            if (!overGap(lx, y, lz)) {
                return;
            }
        }
    }

    /** One block diagonally, without digging, between corners the body can slip past. */
    private void diagonal(int x, int y, int z, int dx, int dz, Sink sink) {
        int nx = x + dx;
        int nz = z + dz;
        if (!clear(nx, y, nz) || !clear(nx, y + 1, nz) || !firmWalkFloor(nx, y - 1, nz)) {
            return;
        }
        boolean a = clear(nx, y, z) && clear(nx, y + 1, z);
        boolean b = clear(x, y, nz) && clear(x, y + 1, nz);
        if (!a && !b || hurts(nx, y, z) || hurts(x, y, nz)) {
            return;
        }
        if (CaveSafety.openDrop(terrain, nx, y, z) >= CaveSafety.SHEER_DROP
            || CaveSafety.openDrop(terrain, x, y, nz) >= CaveSafety.SHEER_DROP
            || CaveSafety.sheerBeside(terrain, nx, y, nz)
            || CaveSafety.lethalRimBeside(terrain, nx, y, nz)
            || CaveSafety.lethalRimBeside(terrain, nx, y, z)
            || CaveSafety.lethalRimBeside(terrain, x, y, nz)
            || CaveSafety.lethalShaftNear(terrain, nx, y, nz)
            || CaveSafety.standingInWater(terrain, nx, y, nz)
            || !CaveSafety.mayStandAt(terrain, nx, y, nz)) {
            return;
        }
        sink.offer(Move.DIAGONAL, nx, y, nz, (a && b ? run : Costs.WALK) * Costs.DIAGONAL, false);
    }

    /**
     * What a step along the ground to the next block straight or diagonally on
     * this level costs, with nothing to dig, place, open, or wade through, and
     * both corners of a diagonal clear, or {@link #INF}.
     */
    double flat(int x, int y, int z, int dx, int dz) {
        int nx = x + dx;
        int nz = z + dz;
        if (!roomy(nx, y, nz) || !firmWalkFloor(nx, y - 1, nz)) {
            return INF;
        }
        if (has(traits(nx, y, nz), WATER)) {
            if (!CaveSafety.mayWadeAt(terrain, nx, y, nz)) {
                return INF;
            }
        } else if (!CaveSafety.mayStandAt(terrain, nx, y, nz)) {
            return INF;
        }
        if (dx == 0 || dz == 0) {
            return run;
        }
        if (CaveSafety.lethalRimBeside(terrain, nx, y, nz)) {
            return INF;
        }
        return roomy(nx, y, z) && roomy(x, y, nz) ? run * Costs.DIAGONAL : INF;
    }

    /** Up a ladder, or straight up on a block placed underfoot. */
    private void up(int x, int y, int z, int here, boolean grounded, Set<Pos> bridgeFloors, Set<Pos> pillarFloors,
                    Sink sink) {
        double head = head(x, y + 2, z);
        if (head == INF) {
            return;
        }
        if (has(traits(x, y + 1, z), CLIMBABLE)) {
            sink.offer(Move.CLIMB_UP, x, y + 1, z, Costs.LADDER_UP + head, false);
        } else if (kit.allowPillar() && grounded && kit.blocks() > 0 && pillarUnderfoot(x, y, z, pillarFloors)
            && !has(here, WATER) && has(here, REPLACEABLE)
            && !(head > 0 && has(traits(x, y + 3, z), LOOSE))) {
            sink.offer(Move.PILLAR, x, y + 1, z, Costs.JUMP + Costs.PLACE + Costs.JUMP_PENALTY + head, true);
        }
    }

    private boolean footing(int x, int feetY, int z, Set<Pos> bridgeFloors, Set<Pos> pillarFloors) {
        int footY = feetY - 1;
        Pos under = new Pos(x, footY, z);
        return standable(x, footY, z) || bridgeFloors.contains(under) || pillarFloors.contains(under);
    }

    /**
     * World-solid or a pillar the route itself stacked on a solid column — never a
     * sneak-bridge floor that might not be placed at execution time.
     */
    boolean pillarUnderfoot(int x, int y, int z, Set<Pos> pillarFloors) {
        return pillarChainSolid(x, y - 1, z, pillarFloors);
    }

    private boolean pillarChainSolid(int x, int footY, int z, Set<Pos> pillarFloors) {
        if (standable(x, footY, z)) {
            return true;
        }
        Pos under = new Pos(x, footY, z);
        if (!pillarFloors.contains(under)) {
            return false;
        }
        return pillarChainSolid(x, footY - 1, z, pillarFloors);
    }

    /** Whether a pillar up would be offered from this cell (for tests). */
    static boolean plansPillar(Terrain terrain, Kit kit, int x, int y, int z, Set<Pos> bridgeFloors,
                               Set<Pos> pillarFloors) {
        Moves moves = new Moves(terrain, kit);
        boolean[] pillar = {false};
        moves.expand(x, y, z, false, false, bridgeFloors, pillarFloors, (move, nx, ny, nz, cost, placed) -> {
            if (move == Move.PILLAR) {
                pillar[0] = true;
            }
        });
        return pillar[0];
    }

    /** Down a ladder, or digging out the block underfoot onto the one below it. Never through a block the route put down. */
    private void down(int x, int y, int z, int here, boolean grounded, Sink sink) {
        int climbBelow = traits(x, y - 1, z);
        if (has(climbBelow, CLIMBABLE) && !has(climbBelow, REPLACEABLE)) {
            sink.offer(Move.CLIMB_DOWN, x, y - 1, z, Costs.LADDER_DOWN, false);
            return;
        }
        if (!grounded || has(here, WATER) || !standable(x, y - 2, z)) {
            return;
        }
        if (CaveSafety.standingInWater(terrain, x, y, z) || CaveSafety.lethalShaftNear(terrain, x, y, z)
            || CaveSafety.lethalShaftNear(terrain, x, y - 1, z)) {
            return;
        }
        double floor = open(x, y - 1, z);
        if (floor != INF && CaveSafety.mayStandAt(terrain, x, y - 1, z)) {
            sink.offer(Move.DOWNWARD, x, y - 1, z, floor + Costs.fall(1), false);
        }
    }

    /**
     * Sprint-swims to a cell beside, above or below, the whole body in water and
     * the head under at one end or both. Going down from the surface first waits
     * for the body to sink until its eyes are under.
     */
    private void dive(int x, int y, int z, Sink sink) {
        boolean under = submerged(x, y, z);
        for (int[] s : SIDES) {
            int nx = x + s[0];
            int ny = y + s[1];
            int nz = z + s[2];
            if ((under || submerged(nx, ny, nz)) && swimmable(nx, ny, nz)) {
                double sinking = !under && s[1] < 0 ? Costs.SINK : 0;
                sink.offer(Move.DIVE, nx, ny, nz, Costs.DIVE + sinking, false);
            }
        }
    }

    /** Puts a boat on open water beside, level or a block down from a bank, and gets in. */
    private void board(int x, int y, int z, Sink sink) {
        if (kit.boat() == Kit.NO_BOAT) {
            return;
        }
        for (int[] d : STRAIGHT) {
            for (int ny = y; ny >= y - 1; ny--) {
                if (boatable(x + d[0], ny, z + d[1])) {
                    sink.offer(Move.ROW, x + d[0], ny, z + d[1], kit.boat() + Costs.BOARD + Costs.ROW, false);
                    break;
                }
            }
        }
    }

    /** Rows on to the next block of open water, straight or diagonally. */
    private void row(int x, int y, int z, Sink sink) {
        for (int[] d : AROUND) {
            if (boatable(x + d[0], y, z + d[1])) {
                double cost = d[0] != 0 && d[1] != 0 ? Costs.ROW * Costs.DIAGONAL : Costs.ROW;
                sink.offer(Move.ROW, x + d[0], y, z + d[1], cost, false);
            }
        }
    }

    /**
     * Open water a boat can sit in: a water surface with room for the rider over
     * it, and nothing solid in the blocks around for a boat, wider than a block, to catch on.
     */
    private boolean boatable(int x, int y, int z) {
        if (!has(traits(x, y, z), WATER) || !free(x, y, z) || !clear(x, y + 1, z) || !clear(x, y + 2, z)) {
            return false;
        }
        for (int[] d : AROUND) {
            if (!free(x + d[0], y, z + d[1]) || !free(x + d[0], y + 1, z + d[1])) {
                return false;
            }
        }
        return true;
    }

    /** Room for the whole body with its feet in water, whatever the head is in. */
    private boolean swimmable(int x, int y, int z) {
        return has(traits(x, y, z), WATER) && free(x, y, z) && free(x, y + 1, z);
    }

    /** The head of a body with its feet here is under water. */
    private boolean submerged(int x, int y, int z) {
        return has(traits(x, y + 1, z), WATER);
    }

    /** Nothing to bump into, nothing that hurts, and known. */
    private boolean free(int x, int y, int z) {
        int cell = traits(x, y, z);
        return has(cell, PASSABLE) && !has(cell, HARMFUL | UNKNOWN);
    }

    /** Falling into this column from level {@code y} would land safely. */
    private boolean overGap(int x, int y, int z) {
        for (int f = y - 1; y - f <= SAFE_DROP; f--) {
            int cell = traits(x, f, z);
            if (has(cell, WATER)) {
                return true;
            }
            if (!has(cell, PASSABLE)) {
                return false;
            }
            if (standable(x, f - 1, z)) {
                return true;
            }
        }
        return false;
    }

    /** Ticks to make a cell the body passes through open, or {@link #INF} for what must not be touched. */
    private double open(int x, int y, int z) {
        int cell = traits(x, y, z);
        if (has(cell, PASSABLE)) {
            return 0;
        }
        if (has(cell, UNKNOWN | HARMFUL)) {
            return INF;
        }
        if (has(cell, OPENABLE)) {
            return Costs.OPEN;
        }
        double ticks = terrain.breakTicks(x, y, z);
        return ticks == INF ? INF : ticks + Costs.BREAK_EXTRA;
    }

    /** Like {@link #open}, for where the head will be: never in water. */
    private double head(int x, int y, int z) {
        return has(traits(x, y, z), WATER) ? INF : open(x, y, z);
    }

    private boolean clear(int x, int y, int z) {
        int cell = traits(x, y, z);
        return has(cell, PASSABLE) && !has(cell, WATER);
    }

    /** Room for the body, feet and head, with nothing there that hurts. */
    private boolean roomy(int x, int y, int z) {
        return clear(x, y, z) && clear(x, y + 1, z) && !hurts(x, y, z);
    }

    private boolean hurts(int x, int y, int z) {
        return has(traits(x, y, z) | traits(x, y + 1, z), HARMFUL);
    }

    private boolean standable(int x, int y, int z) {
        return has(traits(x, y, z), STANDABLE);
    }

    /** Feet land on solid ground, not a vine column with no real floor beneath. */
    private boolean firmWalkFloor(int x, int footY, int z) {
        if (!standable(x, footY, z)) {
            return false;
        }
        return !climbableWithoutSolidGround(x, footY, z);
    }

    private boolean climbableWithoutSolidGround(int x, int y, int z) {
        int cell = traits(x, y, z);
        if (!has(cell, CLIMBABLE)) {
            return false;
        }
        for (int scan = 1; scan <= 6; scan++) {
            int below = traits(x, y - scan, z);
            if (has(below, STANDABLE) && !has(below, CLIMBABLE)) {
                return false;
            }
            if (!has(below, PASSABLE) && !has(below, CLIMBABLE)) {
                return false;
            }
        }
        return true;
    }

    private boolean placeable(int x, int y, int z) {
        int cell = traits(x, y, z);
        return kit.blocks() > 0 && has(cell, REPLACEABLE) && !has(cell, UNKNOWN);
    }

    private int traits(int x, int y, int z) {
        return terrain.traits(x, y, z);
    }
}
