package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class MinerMiningProgressTest {

    @Test
    void bareHandGravelSpeedIsNotRefused() {
        assertFalse(Miner.refuseGravelAtPrepare(1f / 0.6f / 30f));
    }

    @Test
    void zeroProgressBailsAfterConfiguredTicks() {
        assertTrue(Miner.ZERO_PROGRESS_TICKS >= 30);
    }

    @Test
    void zeroProgressDiagnosisMentionsShieldUse() {
        String msg = Miner.zeroProgressDiagnosis(true, Material.IRON_PICKAXE, 0.12f);
        assertTrue(msg.contains("usingItem=true"));
        assertTrue(msg.contains("iron_pickaxe"));
        assertTrue(msg.contains("breakSpeed=0.12"));
    }
}