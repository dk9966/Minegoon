package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.minegoon.world.BuildingBlocks;
import org.junit.jupiter.api.Test;

/** Crafting tables stay in the bag for {@link Crafter}, not spent on routes. */
class CrafterTableTest {

    @Test
    void craftingTableIsNotRouteBuildingBlock() {
        assertFalse(BuildingBlocks.isPathPlaceableName("CRAFTING_TABLE"));
    }
}