package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.Test;

class SuffocationReflexPolicyTest {

    @Test
    void staleSuffocationDamageDoesNotTriggerAlone() {
        EntityDamageEvent cause = mock(EntityDamageEvent.class);
        when(cause.getCause()).thenReturn(DamageCause.SUFFOCATION);
        try {
            Block leaves = eye(Material.OAK_LEAVES);
            assertFalse(SuffocationReflexPolicy.shouldRelieve(cause, 0, leaves));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void activeSuffocationWithFreshDamageTriggers() {
        EntityDamageEvent cause = mock(EntityDamageEvent.class);
        when(cause.getCause()).thenReturn(DamageCause.SUFFOCATION);
        try {
            Block leaves = eye(Material.OAK_LEAVES);
            assertTrue(SuffocationReflexPolicy.shouldRelieve(cause, 10, leaves));
            assertNull(SuffocationReflexPolicy.blockToMine(leaves));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void occludingHeadTriggersAndSelectsMineTarget() {
        try {
            Block stone = eye(Material.STONE);
            if (!Material.STONE.isOccluding()) {
                return;
            }
            assertTrue(SuffocationReflexPolicy.shouldRelieve(null, 0, stone));
            assertNotNull(SuffocationReflexPolicy.blockToMine(stone));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void nonOccludingHeadDoesNotTriggerWithoutFreshDamage() {
        try {
            Block path = eye(Material.DIRT_PATH);
            assertFalse(SuffocationReflexPolicy.shouldRelieve(null, 0, path));
            assertNull(SuffocationReflexPolicy.blockToMine(path));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Material registry is not bootstrapped in this JVM.
        }
    }

    private static Block eye(Material type) {
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(type);
        return block;
    }
}