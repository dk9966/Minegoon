package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.minegoon.world.path.Kit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class GuardingBoatwrightTest {

    @Test
    void refusesCraftWhenSuppressed() {
        Boatwright inner = mock(Boatwright.class);
        when(inner.ticks(org.mockito.ArgumentMatchers.any())).thenReturn(100.0);
        when(inner.make()).thenReturn(true);
        GuardingBoatwright guard = new GuardingBoatwright(inner, () -> true);
        Player player = mock(Player.class);
        assertEquals(Kit.NO_BOAT, guard.ticks(player));
        assertFalse(guard.make());
    }

    @Test
    void delegatesWhenNotSuppressed() {
        Boatwright inner = mock(Boatwright.class);
        when(inner.ticks(org.mockito.ArgumentMatchers.any())).thenReturn(80.0);
        when(inner.make()).thenReturn(true);
        GuardingBoatwright guard = new GuardingBoatwright(inner, () -> false);
        Player player = mock(Player.class);
        assertEquals(80.0, guard.ticks(player));
        assertTrue(guard.make());
    }
}