package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class InventoryStacksTest {

    @Test
    void twoPickaxesNeedTwoSlots() {
        assertEquals(2, InventoryStacks.spreadSlotCount(2, 1));
    }

    @Test
    void cobbleStacksInOneSlot() {
        assertEquals(1, InventoryStacks.spreadSlotCount(64, 64));
        assertEquals(2, InventoryStacks.spreadSlotCount(65, 64));
    }
}