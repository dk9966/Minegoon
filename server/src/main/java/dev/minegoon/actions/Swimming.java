package dev.minegoon.actions;

import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Traits;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * The stroke a player swims with under water. Sprinting with the eyes under
 * lays the body flat, it stays flat for as long as the sprint is held, and it
 * goes where the head points, up and down as well as along. A body sprinting
 * in water does not sink, so one at the surface lets itself sink, unsprinted, until its eyes are under. Toward a cell where
 * the head comes out it swims upright, kicking up. Main thread.
 */
public final class Swimming {

    /** Closer than this to a column's centre, the body rises or sinks straight up it without catching an edge. */
    private static final double CENTRED = 0.15;
    /** Feet aimed this far up a cell: the 0.6-tall swimming body then lies wholly inside it. */
    private static final double DEPTH = 0.2;
    private static final double LEVEL = 0.05;

    private Swimming() {
    }

    /** Turns toward {@code cell} and returns the keys that swim there. */
    public static Controls toward(Player player, Pos cell) {
        Location at = player.getLocation();
        double x = cell.x() + 0.5 - at.getX();
        double y = cell.y() + DEPTH - at.getY();
        double z = cell.z() + 0.5 - at.getZ();
        boolean centred = Math.hypot(x, z) <= CENTRED;
        if (!centred) {
            Look.along(player, new Vector(x, y, z));
        } else if (Math.abs(y) > LEVEL) {
            Look.along(player, new Vector(0, y, 0));
        }
        boolean under = has(Traits.of(cell.offset(0, 1, 0).block(player.getWorld()).getType()), WATER);
        boolean sprint = under && (player.isSwimming() || player.isUnderWater());
        return new Controls(centred ? 0 : 1, 0, !under || y > LEVEL, sprint);
    }
}
