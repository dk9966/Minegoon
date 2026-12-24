package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class SurfaceLogProspectPolicyTest {

    @Test
    void detectsLogGathers() {
        Step.Gather logs = new Step.Gather(ItemSet.of(Material.OAK_LOG), Set.of(Material.OAK_LOG), 1, false);
        assertTrue(SurfaceLogProspectPolicy.surfaceLogGather(logs));
    }

    @Test
    void surfaceFrontierIsShorterThanDeepCaveFrontier() {
        assertTrue(SurfaceLogProspectPolicy.FRONTIER <= 48);
        assertEquals(48, SurfaceLogProspectPolicy.ROAM_RADIUS);
    }

    @Test
    void adjustFindDropsUndergroundWays() {
        Find deep = new Find(List.of(Way.CAVE, Way.ROAM, Way.DIG), 0, 256, 90, List.of("jungle"), List.of(), null);
        Find adjusted = SurfaceLogProspectPolicy.adjustFind(deep);
        assertFalse(adjusted.ways().contains(Way.CAVE));
        assertFalse(adjusted.ways().contains(Way.DIG));
        assertTrue(adjusted.ways().contains(Way.ROAM));
    }

    @Test
    void roamSkipsCurrentSpotAndTooNearPatches() {
        Pos feet = new Pos(0, 70, 0);
        List<Pos> patches = List.of(
            feet,
            new Pos(5, 70, 0),
            new Pos(16, 70, 0),
            new Pos(80, 70, 0));
        List<Pos> picked = SurfaceLogProspectPolicy.selectRoamPatches(feet, patches, List.of(), 4);
        assertEquals(List.of(new Pos(16, 70, 0)), picked);
    }

    @Test
    void visitedOnlyUsesBeenNotRoamDistanceBand() {
        Pos feet = new Pos(0, 70, 0);
        Pos nearbyCliff = new Pos(6, 71, 0);
        assertFalse(SurfaceLogProspectPolicy.alreadyTriedLookout(new ArrayList<>(), nearbyCliff));
        assertFalse(SurfaceLogProspectPolicy.roamDistanceOk(feet, nearbyCliff),
            "roam band is only for selectRoamPatches, not visited()");
    }

    @Test
    void roamDoesNotRePickAlreadyTriedPatches() {
        Pos feet = new Pos(0, 70, 0);
        Pos tree = new Pos(20, 70, 0);
        Pos farther = new Pos(40, 70, 0);
        List<Pos> patches = List.of(feet, tree, farther);
        List<Pos> first = SurfaceLogProspectPolicy.selectRoamPatches(feet, patches, List.of(), 4);
        assertEquals(tree, first.getFirst());
        List<Pos> second = SurfaceLogProspectPolicy.selectRoamPatches(feet, patches, List.of(tree), 4);
        assertEquals(farther, second.getFirst());
        assertFalse(second.contains(feet));
    }
}