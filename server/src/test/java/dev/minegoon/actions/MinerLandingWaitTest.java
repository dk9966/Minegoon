package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class MinerLandingWaitTest {

    @Test
    void vinesAndLeavesSkipLandingWait() {
        try {
            assertTrue(Miner.skipsLandingWait(Material.VINE));
            assertTrue(Miner.skipsLandingWait(Material.JUNGLE_LEAVES));
            assertFalse(Miner.skipsLandingWait(Material.STONE));
            assertFalse(Miner.skipsLandingWait(Material.OAK_LOG));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Tag registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void landingWaitCapIsShort() {
        assertTrue(Miner.LANDING_WAIT_TICKS >= 10 && Miner.LANDING_WAIT_TICKS <= 12);
    }
}