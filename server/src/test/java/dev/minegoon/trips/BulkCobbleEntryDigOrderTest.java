package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BulkCobbleEntryDigOrderTest {

    @Test
    void shallowEntryDigsTwoBlocksBeforeTunnelHeading() {
        assertEquals(2, BulkCobbleEntryTunnel.shallowEntryDigSteps());
    }

}