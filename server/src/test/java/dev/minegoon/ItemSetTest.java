package dev.minegoon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ItemSetTest {

    @Test
    void formatsReadableGoalNames() {
        ItemSet logs = ItemSet.of(Material.OAK_LOG);
        assertEquals("4 oak logs", logs.describeGoal(4));
        assertEquals("oak logs", ItemSet.displayName(Material.OAK_LOG));
    }

    @Test
    void roundTripsFamilyStorageKey() {
        ItemSet logs = ItemSet.of(List.of(Material.OAK_LOG, Material.BIRCH_LOG, Material.JUNGLE_LOG));
        String key = logs.storageKey();
        assertTrue(key.startsWith("set|"));
        assertEquals(logs.members(), ItemSet.fromStorage(key).members());
    }
}