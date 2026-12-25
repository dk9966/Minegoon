package dev.minegoon.trips;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.path.CaveSafety;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Movement checks for reflex dodges and fight strafes so the helper does not step off cliffs. */
public final class CombatMoves {

    private static final double PROBE = 0.55;

    private CombatMoves() {
    }

  /** The feet cell a step that way would enter is not over a sheer drop or harmful block. */
    public static boolean safeStep(Player self, float forward, float strafe) {
        Location at = self.getLocation();
        double yaw = Math.toRadians(at.getYaw());
        double dx = strafe * Math.cos(yaw) - forward * Math.sin(yaw);
        double dz = forward * Math.cos(yaw) + strafe * Math.sin(yaw);
        double length = Math.hypot(dx, dz);
        if (length < 1e-6) {
            return true;
        }
        int x = (int) Math.floor(at.getX() + dx / length * PROBE);
        int z = (int) Math.floor(at.getZ() + dz / length * PROBE);
        int y = at.getBlockY();
        World world = self.getWorld();
        if (lavaOrHarmfulBeside(world, x, y, z)) {
            return false;
        }
        return firmLanding(world, x, y, z);
    }

    /** Combat strafe and retreat must not enter lava or stand on a block over lava. */
    public static boolean lavaOrHarmfulBeside(World world, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Material type = world.getType(x + dx, y + dy, z + dz);
                    if (type == Material.LAVA || Blocks.harmful(type)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean firmLanding(Terrain terrain, int feetX, int feetY, int feetZ) {
        return !CaveSafety.lethalShaftNear(terrain, feetX, feetY, feetZ)
            && CaveSafety.openDrop(terrain, feetX, feetY, feetZ) < CaveSafety.SHEER_DROP
            && !CaveSafety.lavaNear(terrain, feetX, feetY, feetZ);
    }

    private static boolean firmLanding(World world, int x, int y, int z) {
        int depth = 0;
        for (int down = 1; down <= 16; down++) {
            Material below = world.getType(x, y - down, z);
            if (Blocks.harmful(below) || Blocks.fluid(below)) {
                return false;
            }
            if (!Blocks.passable(below) || Blocks.water(below)) {
                return depth < CaveSafety.SHEER_DROP;
            }
            depth++;
            if (depth >= CaveSafety.SHEER_DROP) {
                return false;
            }
        }
        return false;
    }

    /** Drops forward or strafe that would step off a ledge; tries the opposite strafe when one side is unsafe. */
    public static FakePlayer.Controls guard(Player self, FakePlayer.Controls wanted) {
        float side = wanted.strafe();
        if (side != 0 && !safeStep(self, 0, side)) {
            side = safeStep(self, 0, -side) ? -side : 0;
        }
        float forward = wanted.forward() != 0 && !safeStep(self, wanted.forward(), 0) ? 0 : wanted.forward();
        return new FakePlayer.Controls(forward, side, wanted.jump(), wanted.sprint() && forward > 0);
    }
}