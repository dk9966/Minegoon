package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import org.bukkit.Material;

/** Which pre-trip supplies to skip for specific goals — kept out of {@link Foreman} for tests. */
public final class TripSupplyRules {

    private TripSupplyRules() {
    }

    /**
     * Iron ore trips skip the generic "mine trip" kit tools when a stone+ pick is
     * already held — including gathers for {@code raw_iron} while the task goal is
     * something else (such as {@link Material#IRON_PICKAXE}).
     */
    public static boolean skipIronTripShortfall(Material taskGoal, String tripSubject, ItemSet items,
                                                Tutor.Shortfall shortfall, int pickaxesHeld, int furnacesHeld,
                                                boolean stoneOrBetterPick) {
        if (!ironOreTrip(taskGoal, tripSubject)) {
            return false;
        }
        String key = items.storageKey().toLowerCase(java.util.Locale.ROOT);
        if (stoneOrBetterPick && (key.contains("pickaxe") || key.contains("axe") || key.contains("shovel"))) {
            return true;
        }
        if (shortfall.optional() && !key.contains("pickaxe")) {
            return true;
        }
        if (key.contains("shovel") || key.contains("stone_axe") || key.contains("wooden_axe")) {
            return true;
        }
        if (key.contains("pickaxe") && pickaxesHeld >= 1) {
            return true;
        }
        if (key.contains("furnace") && furnacesHeld >= 1) {
            return true;
        }
        return false;
    }

    /**
     * Cobble gathers skip the generic mine-trip axe/shovel/extra pick when a stone+
     * pick is already held.
     */
    public static boolean skipCobbleTripShortfall(String tripSubject, ItemSet items, boolean stoneOrBetterPick) {
        if (!stoneOrBetterPick || tripSubject == null || tripSubject.isBlank()) {
            return false;
        }
        String subject = tripSubject.toLowerCase(java.util.Locale.ROOT);
        if (!subject.contains("cobblestone") && !subject.contains("cobbled_deepslate")) {
            return false;
        }
        String key = items.storageKey().toLowerCase(java.util.Locale.ROOT);
        return key.contains("pickaxe") || key.contains("axe") || key.contains("shovel");
    }

    static boolean ironOreTrip(Material taskGoal, String tripSubject) {
        if (taskGoal == Material.IRON_INGOT || taskGoal == Material.RAW_IRON) {
            return true;
        }
        if (tripSubject == null || tripSubject.isBlank()) {
            return false;
        }
        String subject = tripSubject.toLowerCase(java.util.Locale.ROOT);
        return subject.contains("iron_ore") || subject.contains("raw_iron");
    }

    /**
     * When the task goal is food, deep-trip packing must not stack extra meat on
     * top of the hunt the goal already plans for.
     */
    public static boolean skipEdibleGoalTripShortfall(Material goal, ItemSet items) {
        if (goal == null) {
            return false;
        }
        return skipEdibleGoalTripShortfall(ItemSet.key(goal), items.storageKey());
    }

    static boolean skipEdibleGoalTripShortfall(String goalKey, String packKeys) {
        if (goalKey == null || packKeys == null || !packedFoodGoal(goalKey)) {
            return false;
        }
        String lower = packKeys.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("beef") || lower.contains("pork") || lower.contains("mutton")
            || lower.contains("chicken") || lower.contains("cooked");
    }

    private static boolean packedFoodGoal(String goalKey) {
        String lower = goalKey.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("cooked_") || lower.equals("bread") || lower.equals("baked_potato");
    }
}