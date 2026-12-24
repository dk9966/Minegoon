package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.actions.ActionFailed;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class GatherHarvestGuardTest {

    @Test
    void failsWhenHarvestTargetsEmpty() {
        assertThrows(ActionFailed.class, () -> GatherHarvestGuard.requireHarvestTool(Set.of(), "cobblestone"));
        assertThrows(ActionFailed.class, () -> GatherHarvestGuard.requireHarvestTool(null, "cobblestone"));
    }

    @Test
    void passesWhenToolPresent() {
        Set<Material> stone = EnumSet.of(Material.STONE, Material.COBBLESTONE);
        assertDoesNotThrow(() -> GatherHarvestGuard.requireHarvestTool(stone, "cobblestone"));
    }
}