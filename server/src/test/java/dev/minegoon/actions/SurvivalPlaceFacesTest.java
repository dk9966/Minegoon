package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class SurvivalPlaceFacesTest {

    @Test
    void facesPreferDirectionFromEyesTowardTarget() {
        BlockFace[] faces = SurvivalPlace.facesTowardPlacement(0, 65, 0, 3, 65, 0);
        assertEquals(BlockFace.WEST, faces[0]);
    }

    @Test
    void ceilingPlacementPrefersFaceTowardEyeWhenLookingUp() {
        BlockFace[] faces = SurvivalPlace.facesTowardPlacement(0, 65, 0, 0, 68, 0);
        assertEquals(BlockFace.DOWN, faces[0]);
    }
}