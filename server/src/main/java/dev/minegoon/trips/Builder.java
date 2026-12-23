package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.SurvivalPlace;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Walks into reach and places blocks for shelters, floors, and sneak-bridges. */
public final class Builder {

    private static final int MAX_BRIDGE = 16;
    private static final int MAX_FILL = 512;

    private final Body body;
    private final Mover mover;
    private final SurvivalPlace place;

    public Builder(Body body, Mover mover, SurvivalPlace place) {
        this.body = body;
        this.mover = mover;
        this.place = place;
    }

    /** Walks near {@code cell} and places {@code material} there once. */
    public void placeBlock(Pos cell, Material material, Checkpoint checkpoint) {
        walkToPlace(cell, checkpoint);
        if (!body.main().call(() -> place.place(cell, material))) {
            throw new ActionFailed("could not place " + ItemSet.key(material) + " at " + cell);
        }
    }

    /**
     * From the helper's feet, places solid blocks along {@code axis} (+/- x/z) on the
     * floor level, stepping forward and sneaking at the edge so each span crosses air.
     */
    public int bridgeGap(String axis, int length, Material material, Checkpoint checkpoint) {
        if (length < 1 || length > MAX_BRIDGE) {
            throw new ActionFailed("bridge length must be 1.." + MAX_BRIDGE);
        }
        int dx = 0;
        int dz = 0;
        switch (axis.toLowerCase(Locale.ROOT)) {
            case "east", "+x", "x" -> dx = 1;
            case "west", "-x" -> dx = -1;
            case "south", "+z", "z" -> dz = 1;
            case "north", "-z" -> dz = -1;
            default -> throw new ActionFailed("axis is east, west, north, or south");
        }
        Pos feet = mover.feet();
        int floorY = feet.y() - 1;
        int placed = 0;
        for (int step = 1; step <= length; step++) {
            checkpoint.check();
            Pos cell = new Pos(feet.x() + dx * step, floorY, feet.z() + dz * step);
            Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            if (!Blocks.passable(there)) {
                continue;
            }
            bridgeOne(cell, material, dx, dz, checkpoint);
            placed++;
        }
        if (placed == 0) {
            throw new ActionFailed("bridge placed no blocks");
        }
        return placed;
    }

    /**
     * Fills the axis-aligned box from {@code from} to {@code to} inclusive with
     * {@code material}. When {@code hollow} is true, only the outer shell is filled.
     */
    public int fillBox(Pos from, Pos to, Material material, boolean hollow, Checkpoint checkpoint) {
        int x0 = Math.min(from.x(), to.x());
        int x1 = Math.max(from.x(), to.x());
        int y0 = Math.min(from.y(), to.y());
        int y1 = Math.max(from.y(), to.y());
        int z0 = Math.min(from.z(), to.z());
        int z1 = Math.max(from.z(), to.z());
        int volume = (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (volume > MAX_FILL) {
            throw new ActionFailed("box is too large (" + volume + " cells, max " + MAX_FILL + ")");
        }
        int placed = 0;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (hollow && x > x0 && x < x1 && y > y0 && y < y1 && z > z0 && z < z1) {
                        continue;
                    }
                    Pos cell = new Pos(x, y, z);
                    int bx = x;
                    int by = y;
                    int bz = z;
                    Material there = body.main().call(() -> body.live().type(bx, by, bz));
                    if (!Blocks.passable(there)) {
                        continue;
                    }
                    checkpoint.check();
                    try {
                        placeBlock(cell, material, checkpoint);
                        placed++;
                    } catch (ActionFailed skipped) {
                        // A blocked cell does not cancel the whole shell.
                    }
                }
            }
        }
        return placed;
    }

    private void bridgeOne(Pos cell, Material material, int dx, int dz, Checkpoint checkpoint) {
        Pos stand = cell.offset(-dx, 1, -dz);
        mover.walk(Goal.near(stand, 1.2), checkpoint);
        body.main().run(() -> {
            Player player = body.player();
            player.setSneaking(true);
            LookToward(player, cell, dx, dz);
        });
        for (int attempt = 0; attempt < 3; attempt++) {
            if (body.main().call(() -> place.place(cell, material))) {
                body.main().run(() -> body.player().setSneaking(false));
                return;
            }
            body.main().sleep(2);
        }
        body.main().run(() -> body.player().setSneaking(false));
        throw new ActionFailed("could not bridge at " + cell);
    }

    private void walkToPlace(Pos cell, Checkpoint checkpoint) {
        Pos stand = cell.offset(0, 1, 0);
        if (!mover.walk(Goal.reach(cell), checkpoint)) {
            if (!mover.walk(Goal.near(stand, 2.5), checkpoint)) {
                throw new ActionFailed("could not reach " + cell + " to place a block");
            }
        }
    }

    private static void LookToward(Player player, Pos cell, int dx, int dz) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Location target = cell.feet(world).add(0.5 + dx * 0.3, 0.5, 0.5 + dz * 0.3);
        float yaw = (float) Math.toDegrees(Math.atan2(-(target.getX() - eye.getX()), target.getZ() - eye.getZ()));
        float pitch = (float) Math.toDegrees(
            -Math.atan2(target.getY() - eye.getY(), Math.hypot(target.getX() - eye.getX(), target.getZ() - eye.getZ())));
        FakePlayer.face(player, yaw, pitch);
    }
}