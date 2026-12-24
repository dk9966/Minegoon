package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProspectorTest {

    private static final Pos FEET = new Pos(0, 70, 0);

    @Test
    void offsetsPointAtTheirCompassDirection() {
        assertEquals(0, Prospector.compass(40, 0));
        assertEquals(1, Prospector.compass(30, 30));
        assertEquals(2, Prospector.compass(0, 40));
        assertEquals(4, Prospector.compass(-40, 0));
        assertEquals(6, Prospector.compass(0, -40));
        assertEquals(7, Prospector.compass(30, -30));
        assertEquals(0, Prospector.compass(40, -10));
    }

    @Test
    void diagonalsHaveNoMoreUnseenGroundThanStraightAheadOnceTheViewIsSeen() {
        int[] unseen = Prospector.unseen(22, (dx, dz) -> dx * dx + dz * dz <= 16 * 16);
        for (int direction = 1; direction < unseen.length; direction++) {
            assertTrue(Math.abs(unseen[0] - unseen[direction]) <= unseen[0] / 10,
                unseen[0] + " east against " + unseen[direction] + " in direction " + direction);
        }
    }

    @Test
    void groundAlreadySeenIsNotUnseen() {
        int[] unseen = Prospector.unseen(10, (dx, dz) -> dx > 0);
        assertEquals(0, unseen[0]);
        assertTrue(unseen[4] > 0);
    }

    @Test
    void waterIsWorthNothingAndMountainsPullADeepSearch() {
        List<Vision.Column> horizon = new ArrayList<>();
        for (int d = 32; d <= 224; d += 16) {
            horizon.add(new Vision.Column(new Pos(d, 63, 0), "ocean", true, false));
            horizon.add(new Vision.Column(new Pos(-d, 71, 0), "plains", false, false));
            horizon.add(new Vision.Column(new Pos(0, 120, d), "stony_peaks", false, false));
        }
        double[] deep = Prospector.land(horizon, FEET, true, false);
        assertEquals(0, deep[0]);
        assertEquals(1, deep[4]);
        assertEquals(3, deep[2]);
        assertEquals(1, deep[6], "nothing in sight that way");

        double[] shallow = Prospector.land(horizon, FEET, false, false);
        assertEquals(1, shallow[2]);

        double[] byWater = Prospector.land(horizon, FEET, false, true);
        assertEquals(1, byWater[0]);
    }

    @Test
    void aNotchOfBareRockPullsADeepSearchHarderThanFlatPlains() {
        List<Vision.Column> horizon = List.of(
            new Vision.Column(new Pos(0, 80, 48), "plains", false, false),
            new Vision.Column(new Pos(0, 64, 64), "plains", false, true),
            new Vision.Column(new Pos(0, 82, 80), "plains", false, false),
            new Vision.Column(new Pos(-64, 71, 0), "plains", false, false));
        double[] deep = Prospector.land(horizon, FEET, true, false);
        assertTrue(deep[2] > deep[4], "south " + deep[2] + " should beat flat west " + deep[4]);
        assertTrue(deep[2] > 3);
    }

    @Test
    void aDryNotchIsAPlaceToLookForACaveEvenWhenNoMouthIsVisible() {
        List<Vision.Column> horizon = List.of(
            new Vision.Column(new Pos(0, 80, 48), "plains", false, false),
            new Vision.Column(new Pos(0, 64, 64), "plains", false, false),
            new Vision.Column(new Pos(0, 82, 80), "plains", false, false));
        assertEquals(List.of(new Pos(0, 64, 64)), Prospector.cuts(horizon, FEET));
    }

    @Test
    void bareRockOnASmallSlopeCountsAndStandingInTheNotchDoesNot() {
        Pos notch = new Pos(0, 64, 64);
        List<Vision.Column> slope = List.of(
            new Vision.Column(new Pos(0, 70, 48), "plains", false, false),
            new Vision.Column(notch, "plains", false, true));
        assertEquals(List.of(notch), Prospector.cuts(slope, FEET));
        assertTrue(Prospector.cuts(slope, notch).isEmpty());
    }

    @Test
    void abandonedProspectTargetIsRemembered() {
        List<Pos> been = new ArrayList<>();
        Pos stuck = new Pos(-51, -1, 43);
        Prospector.noteAbandonedProspect(been, stuck);
        assertTrue(been.contains(stuck));
    }

    @Test
    void aWayDownCloseByBeatsOneALittleDeeperFarOff() {
        Pos near = new Pos(20, 60, 0);
        Pos far = new Pos(200, 55, 0);
        Pos ravine = new Pos(200, 0, 0);
        List<Pos> openings = new ArrayList<>(List.of(far, ravine, near));
        openings.sort(Prospector.worthTheWalk(FEET, pos -> FEET.y() - pos.y()));
        assertEquals(List.of(ravine, near, far), openings);
    }
}
