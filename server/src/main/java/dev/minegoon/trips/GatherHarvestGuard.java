package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import java.util.Set;
import org.bukkit.Material;

/** Fails fast when a gather step has no harvest tool left. */
final class GatherHarvestGuard {

    private GatherHarvestGuard() {
    }

    static void requireHarvestTool(Set<Material> harvestTargets, String itemName) {
        if (harvestTargets == null || harvestTargets.isEmpty()) {
            throw new ActionFailed("no tool left to harvest " + itemName);
        }
    }
}