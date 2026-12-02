package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class BlueprintTest {

    @Test
    void whatScanWritesBuildsBackCellForCell() {
        Map<Pos, String> world = Map.of(
            new Pos(10, 64, -5), "lever[face=floor,facing=north,powered=false]",
            new Pos(11, 64, -5), "repeater[delay=2,facing=west,locked=false,powered=false]",
            new Pos(12, 64, -4), "redstone_lamp[lit=false]",
            new Pos(12, 65, -4), "stone");
        String scan = Layout.describe(new Pos(10, 64, -5), new Pos(12, 65, -4), pos -> world.getOrDefault(pos, "air"));

        Blueprint blueprint = Blueprint.parse(scan);

        assertEquals(Map.of(
            new Pos(0, 0, 0), "lever[face=floor,facing=north,powered=false]",
            new Pos(1, 0, 0), "repeater[delay=2,facing=west,locked=false,powered=false]",
            new Pos(2, 0, 1), "redstone_lamp[lit=false]",
            new Pos(2, 1, 1), "stone"), blueprint.cells());
        assertEquals(new Pos(3, 2, 2), blueprint.size());
    }

    @Test
    void aHandWrittenLayoutMayLeaveCellsAloneAndSkipComments() {
        Blueprint blueprint = Blueprint.parse("""
            # A lamp lit by a lever
            Key: a lever[face=floor,facing=north], b redstone_wire, c redstone_lamp
            y 0:
            a b c
            ? . .""");
        assertEquals(Map.of(new Pos(0, 0, 0), "lever[face=floor,facing=north]", new Pos(1, 0, 0), "redstone_wire",
            new Pos(2, 0, 0), "redstone_lamp"), blueprint.cells());
    }

    @Test
    void mistakesSayWhereTheyAre() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
            () -> Blueprint.parse("Key: a stone\ny 0:\na a\na z"));
        assertEquals("\"z\" in layer 1, row 2 is not in the key", unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> Blueprint.parse("Key: a stone\na a"));
        assertThrows(IllegalArgumentException.class, () -> Blueprint.parse("Key: a stone\ny 0:\n. ."));
    }

    @Test
    void builtComparesWhatABuilderSetsAndNotWhatTheCircuitDoes() {
        assertTrue(Blueprint.built("repeater[delay=2,facing=west,powered=true]", "repeater[delay=2,facing=west,powered=false]"));
        assertTrue(Blueprint.built("redstone_lamp[lit=true]", "redstone_lamp[lit=false]"));
        assertTrue(Blueprint.built("redstone_wire[north=side,power=15]", "redstone_wire[north=none,power=0]"));
        assertFalse(Blueprint.built("repeater[delay=2,facing=west]", "repeater[delay=1,facing=west]"));
        assertFalse(Blueprint.built("repeater[facing=west]", "repeater[facing=east]"));
        assertFalse(Blueprint.built("stone", "dirt"));
    }
}
