package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.IronOreProspectPolicy;
import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class ShallowIronWalkBudgetTest {

    @Test
    void shallowIronProspectUsesTighterHardCapThanDefault() {
        assertEquals(45_000, IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_LEG_MS);
        assertTrue(IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_LEG_MS < WalkBudget.PROSPECT_HARD_CAP_MS);
    }

    @Test
    void shallowIronProspectWalkGuardAbortsAfterPocketStall() {
        long[] clock = {1_000L};
        Pos feet = new Pos(0, 37, 0);
        Pos target = new Pos(2, 37, 0);
        WalkProgressGuard guard = new WalkProgressGuard(feet, target,
            IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_LEG_MS,
            IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_POCKET_MS, () -> clock[0]);
        guard.check(feet, target);
        clock[0] += IronOreProspectPolicy.SHALLOW_IRON_PROSPECT_POCKET_MS + 1;
        assertThrows(WalkBudget.WalkStall.class, () -> guard.check(feet, target));
    }
}