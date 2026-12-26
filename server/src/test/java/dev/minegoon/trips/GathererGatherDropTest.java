package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GathererGatherDropTest {

    @Test
    void failedGatherDropTriedOnlyOnce() {
        UUID drop = UUID.randomUUID();
        Set<UUID> failed = new HashSet<>();
        assertFalse(Gatherer.shouldSkipFailedGatherDrop(drop, failed));
        failed.add(drop);
        assertTrue(Gatherer.shouldSkipFailedGatherDrop(drop, failed));
    }
}