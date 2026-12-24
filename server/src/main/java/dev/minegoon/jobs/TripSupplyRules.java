package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import org.bukkit.Material;

/** Which pre-trip supplies to skip for specific goals — kept out of {@link Foreman} for tests. */
public final class TripSupplyRules {

    private TripSupplyRules() {
    }

    /**
     * Raw iron / iron ingot jobs skip the generic "mine trip" shovel and second
     * stone kit tools when the helper already carries picks and a furnace.
     */
    public static boolean skipIronTripShortfall(Material goal, ItemSet items, Tutor.Shortfall shortfall,
                                                int stonePickaxesHeld, int furnacesHeld) {
        if (goal != Material.IRON_INGOT && goal != Material.RAW_IRON) {
            return false;
        }
        if (shortfall.optional() && !items.storageKey().contains("pickaxe")) {
            return true;
        }
        String key = items.storageKey().toLowerCase(java.util.Locale.ROOT);
        if (key.contains("shovel") || key.contains("stone_axe") || key.contains("wooden_axe")) {
            return true;
        }
        if (key.contains("stone_pickaxe") && stonePickaxesHeld >= 1) {
            return true;
        }
        if (key.contains("furnace") && furnacesHeld >= 1) {
            return true;
        }
        return false;
    }
}