package dev.minegoon.trips;

import static dev.minegoon.trips.MobFarm.ARM;
import static dev.minegoon.trips.MobFarm.HEIGHT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.chat.Commands;
import dev.minegoon.trips.MobFarm.Part;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MobFarmTest {

    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final String GROUND = "ground";
    private static final String PILLAR = "pillar";

    /** The farm as the stages leave it, built on nothing but its ground, with every stage checked on the way. */
    private static final Map<Pos, Object> BUILT = build();

    @Test
    void theBuilderEndsWhereAPlayerWaitsWithNoPillarLeft() {
        assertFalse(BUILT.containsValue(PILLAR));
        assertNull(BUILT.get(MobFarm.WAIT));
        assertNull(BUILT.get(MobFarm.WAIT.offset(0, 1, 0)));
    }

    @Test
    void aMobOnTheTrapdoorFallsDownAnOpenShaftOntoTheHopper() {
        assertEquals(Part.TRAPDOOR, BUILT.get(new Pos(0, HEIGHT, 0)));
        for (int y = 1; y < HEIGHT; y++) {
            assertNull(BUILT.get(new Pos(0, y, 0)), "shaft at " + y);
        }
        assertEquals(Part.HOPPER, BUILT.get(new Pos(0, 0, 0)));
        assertEquals(Part.CHEST, BUILT.get(new Pos(0, 0, -1)));
    }

    @Test
    void theCorridorIsClosedOnEverySide() {
        for (int x = -ARM; x <= ARM; x++) {
            for (int y = HEIGHT + 1; y <= HEIGHT + 2; y++) {
                for (int[] face : FACES) {
                    Pos next = new Pos(x + face[0], y + face[1], face[2]);
                    boolean corridor = Math.abs(next.x()) <= ARM && next.z() == 0
                        && next.y() >= HEIGHT + 1 && next.y() <= HEIGHT + 2;
                    assertTrue(corridor || BUILT.get(next) instanceof Part, "open at " + next);
                }
            }
        }
    }

    @Test
    void everyCorridorCellIsWhereMobsSpawnAndKeepWandering() {
        for (int x = -ARM; x <= ARM; x++) {
            double distance = Math.sqrt(new Pos(x, HEIGHT + 1, 0).distanceSquared(MobFarm.WAIT));
            assertTrue(distance >= 24 && distance <= 32, "cell " + x + " is " + distance + " away");
        }
    }

    @Test
    void theCobblestoneIsOneFetch() {
        assertTrue(MobFarm.bill().get(Part.COBBLESTONE) <= Commands.MAX_COUNT);
    }

    @Test
    void theSpaceToClearHoldsEveryBlockOfTheFarm() {
        BUILT.forEach((cell, what) -> assertTrue(what == GROUND || MobFarm.SPACE.contains(cell), cell.toString()));
    }

    private static Map<Pos, Object> build() {
        Map<Pos, Object> world = new HashMap<>();
        MobFarm.GROUND.forEach(cell -> world.put(cell, GROUND));
        Pos feet = new Pos(0, 0, 0);
        for (MobFarm.Stage stage : MobFarm.STAGES) {
            switch (stage) {
                case MobFarm.Place place -> {
                    Pos cell = place.cell();
                    String at = place.part() + " at " + cell + " from " + feet;
                    assertFalse(world.containsKey(cell), "taken: " + at);
                    assertFalse(cell.equals(feet) || cell.equals(feet.offset(0, 1, 0)), "in the body: " + at);
                    assertTrue(reach(feet, cell) <= Goal.REACH, "out of reach: " + at);
                    assertTrue(supported(world, cell), "nothing to place against: " + at);
                    world.put(cell, place.part());
                }
                case MobFarm.Climb climb -> {
                    assertFalse(world.containsKey(feet.offset(0, 2, 0)), "no headroom at " + feet);
                    world.put(feet, PILLAR);
                    feet = feet.offset(0, 1, 0);
                }
                case MobFarm.Walk walk -> {
                    Pos to = walk.feet();
                    assertEquals(1, to.manhattan(feet), "not a step: " + feet + " to " + to);
                    assertEquals(feet.y(), to.y(), "not level: " + feet + " to " + to);
                    assertFalse(world.containsKey(to) || world.containsKey(to.offset(0, 1, 0)), "blocked at " + to);
                    assertTrue(world.containsKey(to.offset(0, -1, 0)), "no floor at " + to);
                    feet = to;
                }
                case MobFarm.Drop drop -> {
                    assertEquals(PILLAR, world.remove(feet.offset(0, -1, 0)), "not on the pillar at " + feet);
                    assertTrue(world.containsKey(feet.offset(0, -2, 0)), "nothing to land on at " + feet);
                    feet = feet.offset(0, -1, 0);
                }
            }
        }
        assertEquals(MobFarm.WAIT, feet);
        return world;
    }

    private static double reach(Pos feet, Pos cell) {
        double dx = cell.x() - feet.x();
        double dy = cell.y() + 0.5 - feet.y() - Goal.EYE_HEIGHT;
        double dz = cell.z() - feet.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean supported(Map<Pos, Object> world, Pos cell) {
        for (int[] face : FACES) {
            if (world.containsKey(cell.offset(face[0], face[1], face[2]))) {
                return true;
            }
        }
        return false;
    }
}
