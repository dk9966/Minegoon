package dev.minegoon.actions;

import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Clearance;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.path.Air;
import java.util.List;
import org.bukkit.entity.Player;

/** Swimming from under water to the nearest place the head is out. Main thread. */
public final class Surfacing {

    private static final Clearance NO_DIGGING = (world, x, y, z) -> Clearance.IMPOSSIBLE;

    private Surfacing() {
    }

    /** See {@link Air#way}: empty when the head is out, null when no air is in reach. */
    public static List<Pos> way(Player player) {
        Terrain live = Terrain.of(BlockReader.live(player.getWorld()), NO_DIGGING);
        return Air.way(live, Pos.standing(player.getLocation()));
    }

    /** Turns toward the next cell of {@code way} and returns the keys that swim there; straight up without one. */
    public static Controls along(Player player, List<Pos> way) {
        Pos next = way == null || way.isEmpty() ? Pos.standing(player.getLocation()).offset(0, 1, 0) : way.getFirst();
        return Swimming.toward(player, next);
    }
}
