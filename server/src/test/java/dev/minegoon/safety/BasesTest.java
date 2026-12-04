package dev.minegoon.safety;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Surveys read a live world, so these feed the map what a survey would find. */
class BasesTest {

    private static final String WORLD = "world";

    private final Bases bases = new Bases((world, x, y, z, type) -> false);

    @Test
    void aLoneTorchIsNoBase() {
        bases.record(WORLD, 0, 0, columns(7, 7, 7, 7), 1);
        assertFalse(bases.contains(WORLD, 7, 7));
    }

    @Test
    void aHouseAndTheGroundAroundItAreABase() {
        bases.record(WORLD, 0, 0, columns(5, 5, 9, 9), 75);
        assertTrue(bases.contains(WORLD, 7, 7));
        assertTrue(bases.contains(WORLD, 9 + Bases.YARD, 7), "the yard runs into the next chunk");
        assertTrue(bases.contains(WORLD, 5 - Bases.YARD, 7), "and the one behind");
        assertFalse(bases.contains(WORLD, 9 + Bases.YARD + 1, 7), "the wild starts past the yard");
        assertFalse(bases.contains(WORLD, 9 + Bases.YARD, 9 + Bases.YARD), "the yard is round");
    }

    @Test
    void aBuildAcrossAChunkBorderCountsAsOne() {
        bases.record(WORLD, 0, 0, columns(15, 0, 15, 3), 4);
        bases.record(WORLD, 1, 0, columns(0, 0, 0, 3), 4);
        assertTrue(bases.contains(WORLD, 15, 1));
        assertTrue(bases.contains(WORLD, 16, 1));
    }

    @Test
    void aBaseTornDownIsWildAgain() {
        bases.record(WORLD, 0, 0, columns(5, 5, 9, 9), 75);
        assertTrue(bases.contains(WORLD, 20, 7));
        bases.record(WORLD, 0, 0, new long[4], 0);
        assertFalse(bases.contains(WORLD, 7, 7));
        assertFalse(bases.contains(WORLD, 20, 7), "the next chunk's yard goes too");
    }

    @Test
    void otherWorldsAreApart() {
        bases.record(WORLD, 0, 0, columns(5, 5, 9, 9), 75);
        assertFalse(bases.contains("nether", 7, 7));
    }

    /** The columns of one chunk from x0, z0 to x1, z1, in chunk coordinates. */
    private static long[] columns(int x0, int z0, int x1, int z1) {
        long[] columns = new long[4];
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int column = z << 4 | x;
                columns[column >> 6] |= 1L << (column & 63);
            }
        }
        return columns;
    }
}
