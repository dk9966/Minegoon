package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import org.bukkit.Tag;

/** Boats must not consume wood or detour across oceans during gather trips. */
public final class GatherBoatPolicy {

    private GatherBoatPolicy() {
    }

    /**
     * True while {@link Gatherer} runs: no auto-boat craft or ROW crossings — local
     * land prospect only (logs, stone, ore).
     */
    public static boolean suppressBoatsDuringGather(Step.Gather step) {
        return true;
    }

    /** Never craft a boat from the item the gather step is collecting (logs/planks). */
    public static boolean gathersWoodLogs(Step.Gather step) {
        if (step.blocks().stream().anyMatch(Tag.LOGS::isTagged)) {
            return true;
        }
        return step.item().members().stream()
            .anyMatch(type -> Tag.LOGS.isTagged(type) || plankFromLog(type));
    }

    private static boolean plankFromLog(org.bukkit.Material type) {
        String key = type.getKey().value();
        return key.endsWith("_planks") || key.endsWith("_boat");
    }
}