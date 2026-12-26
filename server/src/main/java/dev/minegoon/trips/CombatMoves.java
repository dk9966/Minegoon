package dev.minegoon.trips;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.BlockReader;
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
    /** Combat strafe/retreat must not back off a cave ledge taller than a safe hop. */
    public static final int COMBAT_MAX_DROP = 4;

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
        BlockReader live = BlockReader.live(world);
        if (!combatStepClearOfLava(live, at.getBlockX(), y, at.getBlockZ(), x, y, z)) {
            return false;
        }
        if (!combatDropSafe(live, x, y, z)) {
            return false;
        }
        return firmLanding(world, x, y, z);
    }

    public static boolean combatDropSafe(BlockReader live, int toX, int toY, int toZ) {
        return openDropBelow(live, toX, toY, toZ) <= COMBAT_MAX_DROP;
    }

    static int openDropBelow(BlockReader live, int x, int y, int z) {
        int depth = 0;
        for (int f = y - 1; f >= y - 16; f--) {
            Material below = live.type(x, f, z);
            if (Blocks.ground(below) || Blocks.water(below)) {
                return depth;
            }
            if (!Blocks.passable(below)) {
                return depth;
            }
            depth++;
        }
        return depth;
    }

    /**
     * Combat steps may stay in or move to cells at least as far from lava as now,
     * but never into lava or closer to it.
     */
    public static boolean combatStepClearOfLava(BlockReader live, int fromX, int fromY, int fromZ, int toX, int toY,
                                               int toZ) {
        Material feet = live.type(toX, toY, toZ);
        Material head = live.type(toX, toY + 1, toZ);
        if (feet == Material.LAVA || head == Material.LAVA || Blocks.harmful(feet) || Blocks.harmful(head)) {
            return false;
        }
        if (fromX == toX && fromY == toY && fromZ == toZ) {
            return true;
        }
        double from = nearestLavaDistance(live, fromX, fromY, fromZ);
        double to = nearestLavaDistance(live, toX, toY, toZ);
        if (from == Double.POSITIVE_INFINITY) {
            return true;
        }
        return to >= from;
    }

    static double nearestLavaDistance(BlockReader live, int x, int y, int z) {
        double best = Double.POSITIVE_INFINITY;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Material type = live.type(x + dx, y + dy, z + dz);
                    if (type != Material.LAVA) {
                        continue;
                    }
                    double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    best = Math.min(best, dist);
                }
            }
        }
        return best;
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