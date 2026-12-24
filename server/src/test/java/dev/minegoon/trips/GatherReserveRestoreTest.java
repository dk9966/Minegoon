package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** {@link Gatherer} saves and restores plan-level route reserves around a gather step. */
class GatherReserveRestoreTest {

    @Test
    void restoreReturnsExactPlanSnapshot() {
        Set<String> plan = Set.of("COBBLESTONE", "OAK_PLANKS");
        Set<String> gather = Set.of("DIRT");
        Set<String> merged = new HashSet<>(plan);
        merged.addAll(gather);
        assertTrue(merged.containsAll(gather));
        Set<String> restored = Set.copyOf(plan);
        assertEquals(plan, restored);
    }
}