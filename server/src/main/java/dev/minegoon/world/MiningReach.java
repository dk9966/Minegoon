package dev.minegoon.world;

import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Shared reach for gather skips and mining: line-of-sight plus eye-to-block-center distance. */
public final class MiningReach {

    private MiningReach() {
    }

    public static boolean canMine(BlockReader world, Pos feet, Pos block) {
        if (!Goal.reach(block).reached(world, feet)) {
            return false;
        }
        return eyeToCenterWithinReach(feet, block);
    }

    public static boolean canMine(Player player, BlockReader world, Pos block) {
        Pos feet = Pos.standing(player.getLocation());
        if (!Goal.reach(block).reached(world, feet)) {
            return false;
        }
        Location eye = player.getEyeLocation();
        return centerWithinReach(eye.getX(), eye.getY(), eye.getZ(), block);
    }

    /** Same eye position as {@link Goal#reach(Pos)}; used in tests and gather skips. */
    public static boolean eyeToCenterWithinReach(Pos feet, Pos block) {
        double ex = feet.x() + 0.5;
        double ey = feet.y() + Goal.EYE_HEIGHT;
        double ez = feet.z() + 0.5;
        return centerWithinReach(ex, ey, ez, block);
    }

    static boolean centerWithinReach(double ex, double ey, double ez, Pos block) {
        double cx = block.x() + 0.5;
        double cy = block.y() + 0.5;
        double cz = block.z() + 0.5;
        double dx = cx - ex;
        double dy = cy - ey;
        double dz = cz - ez;
        double limit = Goal.REACH + 0.5;
        return dx * dx + dy * dy + dz * dz <= limit * limit;
    }
}