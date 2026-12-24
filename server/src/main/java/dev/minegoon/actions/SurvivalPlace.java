package dev.minegoon.actions;

import dev.minegoon.ItemSet;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import net.minecraft.world.InteractionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/** Places one block the way a survival player does: reach, face, equip, right-click support. */
public final class SurvivalPlace {

    private static final BlockFace[] FACES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
        BlockFace.DOWN, BlockFace.UP};

    private final Body body;
    private String lastFailure;

    public SurvivalPlace(Body body) {
        this.body = body;
    }

    public String lastFailure() {
        return lastFailure;
    }

    /**
     * Puts {@code material} in {@code cell} when the cell is free and a solid neighbour
     * can take a placement click. Consumes one item from the inventory. Main thread.
     */
    public boolean place(Pos cell, Material material) {
        lastFailure = null;
        Player player = body.player();
        World world = player.getWorld();
        if (!Hands.hold(player, material)) {
            lastFailure = "not holding " + ItemSet.key(material);
            return false;
        }
        Material cellType = cell.block(world).getType();
        if (!Blocks.passable(cellType)) {
            lastFailure = "cell occupied by " + ItemSet.key(cellType);
            return false;
        }
        Location target = cell.feet(world).add(0.5, 0.5, 0.5);
        double dist = player.getEyeLocation().distance(target);
        if (dist > Goal.REACH) {
            lastFailure = String.format(Locale.ROOT, "out of reach (%.2f > %.2f)", dist, Goal.REACH);
            return false;
        }
        Location eye = player.getEyeLocation();
        BlockFace[] faces = facesTowardPlacement(eye.getX(), eye.getY(), eye.getZ(), target.getX(), target.getY(),
            target.getZ());
        boolean triedSupport = false;
        InteractionResult lastUse = null;
        Pos lastSupport = null;
        Material lastSupportType = null;
        BlockFace lastToward = null;
        int lastBefore = -1;
        int lastAfter = -1;
        Material lastAfterType = null;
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
            triedSupport = true;
            Look.at(player, target);
            int before = Hands.count(player, ItemSet.of(material));
            InteractionResult use = FakePlayer.useItemOn(player, support, toward);
            lastUse = use;
            lastSupport = new Pos(support.getX(), support.getY(), support.getZ());
            lastSupportType = supportType;
            lastToward = toward;
            lastBefore = before;
            lastAfter = Hands.count(player, ItemSet.of(material));
            lastAfterType = cell.block(world).getType();
            if (use.consumesAction() && lastAfterType == material) {
                player.swingMainHand();
                body.policy().recordPlaced(cell.block(world));
                return lastAfter < before;
            }
        }
        if (!triedSupport) {
            lastFailure = "no solid neighbor around " + cell;
            return false;
        }
        lastFailure = "useOn failed on " + lastSupport + "(" + ItemSet.key(lastSupportType) + ") face=" + lastToward
            + " result=" + lastUse + " afterType=" + ItemSet.key(lastAfterType) + " count=" + lastBefore + "->"
            + lastAfter;
        return false;
    }

    /**
     * Support faces whose normals point toward the player's eyes first (negative dot with
     * eye-to-target ray), so visible side and ceiling faces are tried before occluded ones.
     */
    static BlockFace[] facesTowardPlacement(double eyeX, double eyeY, double eyeZ, double targetX, double targetY,
                                           double targetZ) {
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        BlockFace[] out = FACES.clone();
        Arrays.sort(out, Comparator.comparingDouble(
            face -> dx * face.getModX() + dy * face.getModY() + dz * face.getModZ()));
        return out;
    }
}