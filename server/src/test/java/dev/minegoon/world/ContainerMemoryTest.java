package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ContainerMemoryTest {

    @Test
    void bothHalvesOfAChestRememberTheSameContents() {
        ContainerMemory memory = new ContainerMemory();
        Pos left = new Pos(0, 64, 0);
        Pos right = new Pos(1, 64, 0);
        memory.saw("world", List.of(left, right), Map.of(Material.COAL, 3, Material.DIAMOND, 23));
        assertEquals("holds 23 diamond, 3 coal (opened just now)", memory.recall("world", right));
        assertEquals(memory.recall("world", left), memory.recall("world", right));
        assertNull(memory.recall("world_nether", left));
    }

    @Test
    void anEmptyContainerSaysSo() {
        assertEquals("is empty", ContainerMemory.contents(Map.of()));
    }
}
