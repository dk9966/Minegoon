package dev.minegoon.actions;

import dev.minegoon.ItemSet;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import java.util.Arrays;
import java.util.Comparator;

/** Places one block the way a survival player does: reach, face, equip, right-click support. */
public final class SurvivalPlace {

    private static final BlockFace[] FACES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
        BlockFace.DOWN, BlockFace.UP};

    private final Body body;

    public SurvivalPlace(Body body) {
        this.body = body;
    }

    /**
     * Puts {@code material} in {@code cell} when the cell is free and a solid neighbour
     * can take a placement click. Consumes one item from the inventory. Main thread.
     */
    public boolean place(Pos cell, Material material) {
        Player player = body.player();
        World world = player.getWorld();
        if (!Hands.hold(player, material)) {
            return false;
        }
        if (!Blocks.passable(cell.block(world).getType())) {
            return false;
        }
        Location target = cell.feet(world).add(0.5, 0.5, 0.5);
        if (player.getEyeLocation().distance(target) > Goal.REACH) {
            return false;
        }
        Location eye = player.getEyeLocation();
        BlockFace[] faces = facesTowardPlacement(eye.getX(), eye.getY(), eye.getZ(), target.getX(), target.getY(),
            target.getZ());
        for (BlockFace face : faces) {
            Block support = world.getBlockAt(cell.x() - face.getModX(), cell.y() - face.getModY(), cell.z() - face.getModZ());
            Material supportType = support.getType();
            if (supportType.isAir() || Blocks.passable(supportType)) {
                continue;
            }
            if (!supportType.isSolid() && !Blocks.ground(supportType)) {
                continue;
            }
            BlockFace toward = support.getFace(cell.block(world));
            if (toward == null) {
                continue;
            }
            Look.at(player, target);
            int before = Hands.count(player, ItemSet.of(material));
            if (FakePlayer.useOn(player, support, toward) && cell.block(world).getType() == material) {
                player.swingMainHand();
                body.policy().recordPlaced(cell.block(world));
                return Hands.count(player, ItemSet.of(material)) < before;
            }
        }
        return false;
    }

    /**
     * Support faces most aligned with the click line from the player's eyes toward {@code cell}
     * center, so side and ceiling placements from inside a box work before unrelated faces.
     */
    static BlockFace[] facesTowardPlacement(double eyeX, double eyeY, double eyeZ, double targetX, double targetY,
                                           double targetZ) {
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        BlockFace[] out = FACES.clone();
        Arrays.sort(out, Comparator.comparingDouble(
            face -> -(dx * face.getModX() + dy * face.getModY() + dz * face.getModZ())));
        return out;
    }
}