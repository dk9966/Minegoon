package dev.minegoon.trips;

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

class ShallowCobbleProspectPolicyTest {

    @Test
    void rejectsDeepCaveTargetWhenStillOnSurface() {
        Pos feet = new Pos(0, 55, 0);
        Pos deep = new Pos(0, -30, 0);
        assertFalse(ShallowCobbleProspectPolicy.allowCaveTarget(feet, deep));
        assertTrue(ShallowCobbleProspectPolicy.allowCaveTarget(feet, new Pos(0, 50, 0)));
    }

    @Test
    void adjustFindDropsCavernWay() {
        Find deep = new Find(List.of(Way.CAVE, Way.CAVERN, Way.DIG), -64, 320, 40, List.of(), List.of(), null);
        Find shallow = ShallowCobbleProspectPolicy.adjustFind(deep);
        assertFalse(shallow.ways().contains(Way.CAVERN));
        assertTrue(shallow.low() >= ShallowCobbleProspectPolicy.MIN_PROSPECT_Y);
    }

    @Test
    void detectsShallowCobbleGatherStep() {
        Step.Gather cobble = new Step.Gather(ItemSet.of(Material.COBBLESTONE), Set.of(Material.STONE), 3, false);
        assertTrue(ShallowCobbleProspectPolicy.shallowCobbleGather(cobble));
    }
}