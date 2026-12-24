package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionDepthRules;
import java.lang.reflect.Method;
import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class MissionToolsDepthTest {

    @Test
    void depthOnlyMissionDetected() throws Exception {
        assertTrue(MissionDepthRules.depthOnly(new Mission.Plan(List.of(), List.of(Mission.Check.yAtMost(-54)))));
    }

    @Test
    void travelSupplyRejectsDiamondDecoy() throws Exception {
        Method travelSupply = MissionTools.class.getDeclaredMethod("travelSupply", ItemSet.class);
        travelSupply.setAccessible(true);
        assertFalse((Boolean) travelSupply.invoke(null, ItemSet.of(Material.DIAMOND)));
        assertTrue((Boolean) travelSupply.invoke(null, ItemSet.of(Material.TORCH)));
    }
}