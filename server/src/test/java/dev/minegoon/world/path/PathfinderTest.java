package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.CLIMBABLE;
import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;
import static dev.minegoon.world.Traits.OPENABLE;
import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.REPLACEABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PathfinderTest {

    private static final int POOL = PASSABLE | WATER | REPLACEABLE;
    private static final int MAGMA = LAVA | HARMFUL | REPLACEABLE;
    private static final int LADDER = PASSABLE | CLIMBABLE;
    private static final int VINE = PASSABLE | CLIMBABLE | REPLACEABLE;
    /** Neither passable nor standable, so neither walked through nor stood on. */
    private static final int FENCE = 0;
    private static final Pos START = new Pos(0, 0, 0);
    private static final Kit BLOCKS = new Kit(64, false, true);

    @Test
    void sprintsAcrossFlatGround() {
        Path path = find(new Grid(), Kit.BARE, new Pos(10, 0, 0));
        assertTrue(path.complete());
        assertEquals(List.of(Move.TRAVERSE), moves(path));
        assertEquals(10 * Costs.SPRINT, path.cost(), 1e-6);
    }

    @Test
    void cutsCornersDiagonally() {
        Path path = find(new Grid(), Kit.BARE, new Pos(6, 0, 6));
        assertEquals(List.of(Move.DIAGONAL), moves(path));
        assertEquals(6, path.steps().size());
    }

    @Test
    void walksAStraightLineToAGoalOffTheCompassLines() {
        Pos goal = new Pos(30, 0, 11);
        Path path = find(new Grid(), Kit.BARE, goal);
        assertTrue(path.complete());
        assertEquals(30, path.steps().size());
        for (Step step : path.steps()) {
            double onLine = step.to().x() * (double) goal.z() / goal.x();
            assertTrue(Math.abs(step.to().z() - onLine) <= 0.5, step.toString());
        }
    }

    @Test
    void stepsAroundWhatStandsOnTheStraightLine() {
        Grid grid = new Grid().fill(6, 0, 2, 6, 1, 3, STONE);
        Path path = find(grid, Kit.BARE, new Pos(12, 0, 5));
        assertTrue(path.complete());
        assertTrue(path.steps().stream().noneMatch(step -> step.to().x() == 6 && step.to().z() >= 2 && step.to().z() <= 3));
    }

    @Test
    void jumpsUpAStepAndWalksOffTheOtherSide() {
        Grid grid = new Grid().fill(3, 0, -10, 3, 0, 10, STONE);
        Path path = find(grid, Kit.BARE, new Pos(6, 0, 0));
        assertTrue(moves(path).containsAll(List.of(Move.ASCEND, Move.DESCEND)));
    }

    @Test
    void pillarsUpACliffOnlyWithBlocksToPlace() {
        Grid grid = new Grid().fill(3, 0, -40, 40, 3, 40, STONE);
        Pos top = new Pos(5, 4, 0);
        assertFalse(reaches(find(grid, Kit.BARE, top)));
        Path path = find(grid, BLOCKS, top);
        assertTrue(reaches(path));
        assertTrue(moves(path).contains(Move.PILLAR));
    }

    @Test
    void willNotWalkAlongVinesWithNothingUnderThem() {
        Grid grid = new Grid().fill(1, -1, 0, 6, -1, 0, AIR).fill(1, 0, 0, 6, 0, 0, VINE);
        Path path = find(grid, BLOCKS, new Pos(8, 0, 0));
        assertTrue(path.complete());
        assertTrue(path.steps().stream().noneMatch(step -> step.to().y() == 0 && step.to().z() == 0
            && step.to().x() >= 1 && step.to().x() <= 6
            && (step.move() == Move.TRAVERSE || step.move() == Move.DIAGONAL)));
    }

    @Test
    void walksThroughVinesStandingOnSolidGround() {
        Grid grid = new Grid().fill(1, 0, 0, 6, 0, 0, VINE);
        Path path = find(grid, Kit.BARE, new Pos(8, 0, 0));
        assertTrue(path.complete());
        assertTrue(path.steps().stream().anyMatch(step -> step.move() == Move.TRAVERSE && step.to().x() >= 1
            && step.to().x() <= 6 && step.to().y() == 0));
    }

    @Test
    void climbsALadder() {
        Grid grid = new Grid().fill(3, 0, -40, 40, 5, 40, STONE).fill(2, 0, 0, 2, 5, 0, LADDER);
        Path path = find(grid, Kit.BARE, new Pos(4, 6, 0));
        assertTrue(path.complete());
        assertTrue(moves(path).contains(Move.CLIMB_UP));
    }

    @Test
    void neverClimbsDownThroughABlockItPlaced() {
        Grid grid = new Grid().fill(2, -20, -40, 8, -1, 40, AIR).fill(2, -20, 0, 2, -1, 0, VINE);
        Path path = find(grid, BLOCKS, new Pos(2, -20, 0));
        Set<Pos> placed = new HashSet<>();
        for (Step step : path.steps()) {
            assertFalse(placed.contains(step.to()), "goes into its own block at " + step.to());
            if (step.floor() != null) {
                placed.add(step.floor());
            }
        }
    }

    @Test
    void jumpsAGapItCouldSurviveFallingInto() {
        Grid grid = new Grid().fill(2, -3, -40, 4, -1, 40, AIR);
        Path path = find(grid, Kit.BARE, new Pos(8, 0, 0));
        assertTrue(moves(path).contains(Move.PARKOUR));
        assertTrue(path.steps().stream().allMatch(step -> step.to().y() == 0));
    }

    @Test
    void bridgesARavineItCannotJump() {
        Grid grid = new Grid().fill(2, -20, -40, 8, -1, 40, AIR);
        Pos across = new Pos(10, 0, 0);
        assertFalse(reaches(find(grid, Kit.BARE, across)));
        Path path = find(grid, BLOCKS, across);
        assertTrue(reaches(path));
        assertTrue(path.steps().stream().allMatch(step -> step.to().y() == 0));
    }

    @Test
    void neverStepsIntoLava() {
        Grid grid = new Grid().fill(2, -1, -3, 6, -1, 3, MAGMA);
        Path path = find(grid, Kit.BARE, new Pos(8, 0, 0));
        assertTrue(path.complete());
        for (Step step : path.steps()) {
            Pos to = step.to();
            assertFalse(to.x() >= 2 && to.x() <= 6 && Math.abs(to.z()) <= 3, "stood over lava at " + to);
        }
    }

    @Test
    void swimsWithTheHeadOut() {
        Grid grid = new Grid().fill(2, -4, -40, 8, 0, 40, POOL);
        Path path = find(grid, Kit.BARE, new Pos(10, 0, 0));
        assertTrue(path.complete());
        assertTrue(moves(path).contains(Move.SWIM));
        assertTrue(path.steps().stream().allMatch(step -> step.to().y() >= 0));
    }

    @Test
    void divesUnderAWallInTheWater() {
        Grid grid = lake(12).fill(6, -1, -40, 7, 3, 40, STONE);
        Path path = find(grid, Kit.BARE, new Pos(14, 0, 0));
        assertTrue(reaches(path));
        assertTrue(moves(path).contains(Move.DIVE));
        assertBreathes(grid, path, Air.FULL);
    }

    @Test
    void neverSwimsFurtherUnderThanItCouldSwimBack() {
        Grid grid = lake(36).fill(4, -1, -40, 30, 3, 40, STONE);
        assertFalse(reaches(find(grid, Kit.BARE, new Pos(38, 0, 0))));
    }

    @Test
    void breathesAtAHoleBetweenTwoDives() {
        Grid grid = new Grid().fill(-3, 0, -5, 40, 5, 5, STONE).fill(3, 1, -4, 35, 5, 4, POOL)
            .fill(8, 5, -5, 26, 9, 5, STONE).fill(17, 5, 0, 17, 5, 0, POOL).fill(17, 6, 0, 17, 9, 0, AIR);
        Path path = Pathfinder.find(grid, Kit.BARE, new Pos(0, 6, 0), Goal.near(new Pos(38, 6, 0), 0.5), Set.of(), 200);
        assertTrue(reaches(path));
        assertTrue(path.steps().stream().anyMatch(step -> step.to().equals(new Pos(17, 5, 0))));
        assertBreathes(grid, path, Air.FULL);
    }

    @Test
    void doesNotGoUnderShortOfBreath() {
        Grid grid = lake(12).fill(6, -1, -40, 7, 3, 40, STONE);
        Pos start = new Pos(5, 0, 0);
        Kit winded = new Kit(0, false, true, Kit.NO_BOAT, false, Air.SPARE, 0);
        Path path = Pathfinder.find(grid, winded, start, Goal.near(new Pos(14, 0, 0), 0.5), Set.of(), 200);
        if (path != null) {
            assertBreathes(grid, path, winded.air());
            assertTrue(path.steps().getFirst().move() != Move.DIVE);
        }
    }

    @Test
    void rowsALongCrossingWhenItHasABoat() {
        Pos across = new Pos(38, 0, 0);
        assertFalse(moves(find(lake(36), Kit.BARE, across)).contains(Move.ROW));
        Path path = find(lake(36), boat(0), across);
        assertTrue(reaches(path));
        assertTrue(moves(path).contains(Move.ROW));
        assertTrue(path.cost() < find(lake(36), Kit.BARE, across).cost());
    }

    @Test
    void swimsAPondRatherThanGetTheBoatOut() {
        Path path = find(lake(8), boat(0), new Pos(10, 0, 0));
        assertTrue(reaches(path));
        assertFalse(moves(path).contains(Move.ROW));
    }

    @Test
    void craftsABoatOnlyForACrossingThatPaysForIt() {
        double crafting = 40;
        assertTrue(moves(find(lake(36), boat(crafting), new Pos(38, 0, 0))).contains(Move.ROW));
        assertFalse(moves(find(lake(16), boat(crafting), new Pos(18, 0, 0))).contains(Move.ROW));
    }

    @Test
    void keepsRowingWhenItStartsInTheBoat() {
        Kit aboard = new Kit(0, false, true, Kit.NO_BOAT, true, Air.FULL, 0);
        Path path = Pathfinder.find(lake(36), aboard, new Pos(10, 0, 0), Goal.near(new Pos(38, 0, 0), 0.5), Set.of(), 200);
        assertTrue(reaches(path));
        assertEquals(Move.ROW, path.steps().getFirst().move());
    }

    @Test
    void dropsOnlyAsFarAsIsSafeUnlessItCarriesABucket() {
        Grid grid = new Grid().fill(1, -10, -40, 40, -1, 40, AIR);
        Pos below = new Pos(4, -10, 0);
        assertFalse(reaches(find(grid, Kit.BARE, below)));
        Path path = find(grid, new Kit(0, true, true), below);
        assertTrue(reaches(path));
        assertEquals(Move.FALL, path.steps().getFirst().move());
    }

    @Test
    void dropsOffAPerchOnlyWithTheHealthTheFallTakes() {
        Pos ground = new Pos(5, -6, 0);
        assertFalse(reaches(find(perch(), Kit.BARE, ground)));
        assertFalse(reaches(find(perch(), new Kit(0, false, true, Kit.NO_BOAT, false, Air.FULL, 2), ground)));
        Path path = find(perch(), new Kit(0, false, true, Kit.NO_BOAT, false, Air.FULL, 3), ground);
        assertTrue(reaches(path));
        assertEquals(Move.FALL, path.steps().getFirst().move());
    }

    @Test
    void takesStepsDownRatherThanAFallThatHurts() {
        Grid grid = perch();
        for (int x = 1; x <= 5; x++) {
            grid.fill(x, -6, 0, x, -1 - x, 0, STONE);
        }
        Path path = find(grid, new Kit(0, false, true, Kit.NO_BOAT, false, Air.FULL, 10), new Pos(-3, -6, 0));
        assertTrue(reaches(path));
        int y = START.y();
        for (Step step : path.steps()) {
            assertTrue(y - step.to().y() <= Moves.SAFE_DROP, "fell from " + y + " to " + step.to());
            y = step.to().y();
        }
    }

    @Test
    void digsThroughAWallItCannotGoAround() {
        Grid grid = new Grid().fill(4, 0, -40, 5, 2, 40, STONE).digging(8);
        Path path = find(grid, Kit.BARE, new Pos(8, 0, 0));
        assertTrue(path.complete());
        assertTrue(path.steps().stream().allMatch(step -> Math.abs(step.to().z()) <= 1));
    }

    @Test
    void goesThroughAGateInAFence() {
        Grid grid = new Grid().fill(3, 0, -40, 3, 0, 40, FENCE).fill(3, 0, 5, 3, 0, 5, OPENABLE);
        Path path = find(grid, Kit.BARE, new Pos(6, 0, 0));
        assertTrue(path.complete());
        assertTrue(path.steps().stream().anyMatch(step -> step.to().equals(new Pos(3, 0, 5))));
    }

    @Test
    void returnsTheWayPartWhenTheGoalIsOutOfSight() {
        Path path = find(new Grid(), Kit.BARE, new Pos(500, 0, 0));
        assertNotNull(path);
        assertFalse(path.complete());
        assertTrue(path.end().x() > 20);
    }

    /** The start stands on a lone column, six blocks over the ground on every side, like a tree top. */
    private static Grid perch() {
        return new Grid().fill(-40, -6, -40, 40, -1, 40, AIR).fill(0, -6, 0, 0, -1, 0, STONE);
    }

    private static Path find(Grid grid, Kit kit, Pos goal) {
        return Pathfinder.find(grid, kit, START, Goal.near(goal, 0.5), Set.of(), 200);
    }

    /** Deep water from x 2 to {@code east} right across the grid, its surface level with the banks. */
    private static Grid lake(int east) {
        return new Grid().fill(2, -4, -40, east, 0, 40, POOL);
    }

    /** Along the whole route, the body could always have turned back for air and come up with some to spare. */
    private static void assertBreathes(Grid grid, Path path, double air) {
        double under = 0;
        for (Step step : path.steps()) {
            Pos to = step.to();
            if (has(grid.traits(to.x(), to.y() + 1, to.z()), WATER)) {
                double held = under == 0 ? Math.min(step.cost(), Costs.DIVE) : step.cost();
                under += held;
                air -= held;
                assertTrue(Air.lasts(air, under), "short of air at " + to + ": " + air + " left, " + under + " under");
            } else {
                under = 0;
                air = Math.min(Air.FULL, air + 4 * step.cost());
            }
        }
    }

    private static Kit boat(double ticksToHaveOne) {
        return new Kit(0, false, true, ticksToHaveOne, false, Air.FULL, 0);
    }

    private static boolean reaches(Path path) {
        return path != null && path.complete();
    }

    private static List<Move> moves(Path path) {
        return path.steps().stream().map(Step::move).distinct().toList();
    }
}
