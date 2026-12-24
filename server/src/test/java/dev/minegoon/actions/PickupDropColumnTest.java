package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class PickupDropColumnTest {

    @Test
    void mineColumnIncludesDropSevenBlocksBelowWallOre() {
        Pos mined = new Pos(-59, 22, 45);
        assertTrue(Pickup.inDropColumn(mined, -59.1, 15.0, 45.2, 4));
    }

    @Test
    void mineColumnIncludesDropNineteenBlocksBelowDeepslateOre() {
        Pos mined = new Pos(-34, -2, 21);
        assertTrue(Pickup.inDropColumn(mined, -33.9, -21.0, 20.2, 4));
        assertFalse(Pickup.inDropColumn(mined, -33.9, -27.0, 20.2, 4));
    }

    @Test
    void mineColumnRejectsFarHorizontalAtSameDepth() {
        Pos mined = new Pos(0, 10, 0);
        assertFalse(Pickup.inDropColumn(mined, 8.0, 5.0, 0.0, 4));
        assertTrue(Pickup.inDropColumn(mined, 5.9, 5.0, 0.0, 4));
    }

    @Test
    void looseGatherColumnAroundFeet() {
        Pos feet = new Pos(-42, 10, 35);
        assertTrue(Pickup.inLooseGatherColumn(feet, -42.0, 15.0, 35.1));
        assertFalse(Pickup.inLooseGatherColumn(feet, -55.0, 15.0, 35.1));
    }
}