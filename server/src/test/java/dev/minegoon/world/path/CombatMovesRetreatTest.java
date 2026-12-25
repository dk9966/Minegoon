package dev.minegoon.world.path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.CombatMoves;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class CombatMovesRetreatTest {

    @Test
    void canRetreatAwayFromLavaInSameBlockCell() {
        BlockReader world = lavaEastOfBot();
        assertTrue(CombatMoves.combatStepClearOfLava(world, 0, 64, 0, 0, 64, 0));
    }

    @Test
    void canStepToCellFartherFromLava() {
        BlockReader world = lavaEastOfBot();
        assertTrue(CombatMoves.combatStepClearOfLava(world, 0, 64, 0, -1, 64, 0));
    }

    @Test
    void rejectsStepTowardLava() {
        BlockReader world = lavaEastOfBot();
        assertFalse(CombatMoves.combatStepClearOfLava(world, 0, 64, 0, 1, 64, 0));
    }

  @Test
    void rejectsStepIntoLavaCell() {
        BlockReader world = lavaEastOfBot();
        assertFalse(CombatMoves.combatStepClearOfLava(world, 0, 64, 0, 2, 64, 0));
    }

    private static BlockReader lavaEastOfBot() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 63, 0), Material.STONE);
        cells.put(new Pos(-1, 63, 0), Material.STONE);
        cells.put(new Pos(1, 63, 0), Material.STONE);
        cells.put(new Pos(2, 64, 0), Material.LAVA);
        cells.put(new Pos(2, 63, 0), Material.LAVA);
        return reader(cells);
    }

    private static BlockReader reader(Map<Pos, Material> cells) {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                return cells.getOrDefault(new Pos(x, y, z), Material.AIR);
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return type(x, y, z).createBlockData();
            }
        };
    }
}