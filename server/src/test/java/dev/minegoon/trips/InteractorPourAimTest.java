package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class InteractorPourAimTest {

    @Test
    void primaryPourAimTargetsSolidFloorBelowAirBasin() {
        Pos hole = new Pos(-29, 66, -50);
        Interactor.PourAim aim = Interactor.primaryPourAim(hole);
        assertEquals(new Pos(-29, 65, -50), aim.block());
        assertEquals(BlockFace.UP, aim.face());
    }

    @Test
    void pourAimsListFloorUpFirstThenAdjacentWalls() {
        Pos hole = new Pos(0, 64, 0);
        List<Interactor.PourAim> aims = Interactor.pourAimsForAirCell(hole);
        assertTrue(aims.size() >= 5);
        assertEquals(Interactor.primaryPourAim(hole), aims.getFirst());
        assertEquals(new Pos(1, 64, 0), aims.get(1).block());
        assertEquals(BlockFace.WEST, aims.get(1).face());
        assertEquals(new Pos(-1, 64, 0), aims.get(2).block());
        assertEquals(BlockFace.EAST, aims.get(2).face());
    }

    @Test
    void waterSourceAtBasinAcceptsWaterInAirCell() {
        RecordingReader world = new RecordingReader();
        world.put(0, 64, 0, Material.WATER);
        assertTrue(Interactor.waterSourceAtBasin(world, new Pos(0, 64, 0)));
    }

    @Test
    void waterSourceAtBasinRejectsWaterOnlyBelowBasin() {
        RecordingReader world = new RecordingReader();
        world.put(0, 63, 0, Material.WATER);
        assertFalse(Interactor.waterSourceAtBasin(world, new Pos(0, 64, 0)));
    }
}