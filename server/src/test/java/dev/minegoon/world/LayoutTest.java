package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class LayoutTest {

    @Test
    void aBoxIsWrittenLayerByLayerWithAKey() {
        Map<Pos, String> blocks = Map.of(
            new Pos(10, 64, 5), "stone",
            new Pos(11, 64, 5), "repeater[delay=2,facing=east]",
            new Pos(10, 64, 6), "stone",
            new Pos(11, 65, 6), "redstone_lamp[lit=false]");
        String said = Layout.describe(new Pos(11, 65, 6), new Pos(10, 64, 5), pos -> {
            if (pos.equals(new Pos(11, 64, 6))) {
                return null;
            }
            return blocks.getOrDefault(pos, "air");
        });
        assertEquals("""
            From 10 64 5 to 11 65 6. One layer per y, rows go south from z 5, cells go east from x 10.
            Key: . air, ? hidden, a stone, b repeater[delay=2,facing=east], c redstone_lamp[lit=false]
            y 64:
            a b
            a ?
            y 65:
            . .
            . c""", said);
    }

    @Test
    void symbolsNeverRunOut() {
        assertEquals("a", Layout.symbol(0));
        assertEquals("Z", Layout.symbol(51));
        assertEquals("a1", Layout.symbol(52));
    }

    @Test
    void bigBoxesAreRefused() {
        assertTrue(Layout.problem(new Pos(0, 0, 0), new Pos(31, 3, 31)).isEmpty());
        assertTrue(Layout.problem(new Pos(0, 0, 0), new Pos(32, 0, 0)).isPresent());
        assertTrue(Layout.problem(new Pos(0, 0, 0), new Pos(31, 4, 31)).isPresent());
    }
}
