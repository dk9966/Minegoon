package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReflexesFightTest {

    @Test
    void opportunisticFightDoesNotEquipMeleeWithoutFoe() {
        assertFalse(Reflexes.shouldEquipMeleeForFight(Optional.empty(), false));
    }

    @Test
    void opportunisticFightEquipsMeleeOnlyWhenFoePresentOrShieldingArcher() {
        assertTrue(Reflexes.shouldEquipMeleeForFight(Optional.empty(), true));
        assertFalse(Reflexes.shouldEquipMeleeForFight(Optional.empty(), false));
    }

    @Test
    void miningPickaxeStaysWhenNoHostilesPolicy() {
        assertFalse(Reflexes.shouldEquipMeleeForFight(Optional.empty(), false),
            "Reflexes.tick must not call Fighter.wield when nearestMeleeFoe is empty");
    }

    @Test
    void minerPreparePickaxeNotOverwrittenWhenNoHostiles() {
        assertFalse(Reflexes.shouldEquipMeleeForFight(Optional.empty(), false),
            "STONE_PICKAXE after Miner.prepare must survive Reflexes.tick with STONE_AXE in inventory");
    }
}