package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ShallowCobbleGatherFallbackTest {

    @Test
    void entryDigAfterStallWalksOrTime() {
        long now = 1_000_000;
        assertFalse(ShallowCobbleGatherFallback.entryDigNow(now - 5_000, 0, now));
        assertTrue(ShallowCobbleGatherFallback.entryDigNow(now - 16_000, 0, now));
        assertTrue(ShallowCobbleGatherFallback.entryDigNow(now - 1_000, 2, now));
    }

    @Test
    void skipCliffClusterAddsSameYBand() {
        Set<Pos> skipped = new HashSet<>();
        ShallowCobbleGatherFallback.skipCliffCluster(skipped, new Pos(-38, 61, -49));
        assertTrue(skipped.contains(new Pos(-38, 61, -51)));
        assertTrue(skipped.contains(new Pos(-39, 61, -50)));
    }

    @Test
    void shallowCobbleBlocksIncludeStone() {
        assertTrue(ShallowCobbleGatherFallback.wantsShallowCobble(Set.of(Material.STONE, Material.COBBLESTONE)));
    }

    private static void assertFalse(boolean value) {
        org.junit.jupiter.api.Assertions.assertFalse(value);
    }
}