package dev.minegoon.harness;

import dev.minegoon.spawn.Helper;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lab-only lines the task harness can grep from helper chat or mission records.
 * Format: {@code [harness] milestone:<id>} — see docs/07-task-testing.md.
 */
public final class HarnessMarks {

    public static final String PREFIX = "[harness] milestone:";

    private static final Set<String> EMITTED = ConcurrentHashMap.newKeySet();

    private HarnessMarks() {
    }

    /** Clears harness milestones at the start of each lab trip so later steps cannot inherit them. */
    public static void beginTrip() {
        EMITTED.clear();
    }

    /** Emits once per trip for {@code id} (e.g. nether_fortress, stronghold, ender_dragon). */
    public static void milestone(Helper helper, String id) {
        if (id == null || id.isBlank() || !EMITTED.add(id.toLowerCase(Locale.ROOT))) {
            return;
        }
        helper.say(PREFIX + id.toLowerCase(Locale.ROOT));
    }

    /** @see #milestone(Helper, String) */
    public static boolean emitted(String id) {
        return id != null && !id.isBlank() && EMITTED.contains(id.toLowerCase(Locale.ROOT));
    }

    public static void advancement(Helper helper, String advancementKey) {
        if (advancementKey == null || advancementKey.isBlank()) {
            return;
        }
        String key = advancementKey.toLowerCase(Locale.ROOT).replace('/', '_');
        if ("end_kill_dragon".equals(key)) {
            milestone(helper, "ender_dragon");
        }
    }
}