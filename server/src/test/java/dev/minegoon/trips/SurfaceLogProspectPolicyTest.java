package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void nearbyLookoutsMayRevisitDespiteEarlierGather() {
        Pos feet = new Pos(0, 70, 0);
        Pos tree = new Pos(30, 72, 10);
        assertTrue(SurfaceLogProspectPolicy.mayRevisitLookout(feet, tree));
        assertFalse(SurfaceLogProspectPolicy.mayRevisitLookout(feet, new Pos(80, 70, 0)));
    }
}