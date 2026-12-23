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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Walks into reach and places blocks for shelters, floors, and sneak-bridges. */
public final class Builder {

    private static final int MAX_BRIDGE = 16;
    private static final int MAX_FILL = 512;
    private static final int MAX_FILL_PASSES = 12;
    private static final FakePlayer.Controls SNEAK_STILL = new FakePlayer.Controls(0, 0, false, false, true);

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
        int overAir = 0;
        for (int step = 1; step <= length; step++) {
            checkpoint.check();
            Pos cell = new Pos(feet.x() + dx * step, floorY, feet.z() + dz * step);
            if (spansAir(cell)) {
                overAir++;
                continue;
            }
            if (!needsBridge(cell)) {
                continue;
            }
            bridgeOne(cell, material, dx, dz, checkpoint);
            if (!spansAir(cell)) {
                throw new ActionFailed("bridge at " + cell + " did not span air");
            }
            overAir++;
        }
        if (overAir == 0) {
            throw new ActionFailed("bridge placed no spans over air");
        }
        return overAir;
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
        List<Pos> pending = new ArrayList<>();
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
                    if (Blocks.passable(there)) {
                        pending.add(cell);
                    }
                }
            }
        }
        int placed = 0;
        for (int pass = 0; pass < MAX_FILL_PASSES && !pending.isEmpty(); pass++) {
            int passPlaced = 0;
            Iterator<Pos> cells = pending.iterator();
            while (cells.hasNext()) {
                Pos cell = cells.next();
                Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (!Blocks.passable(there)) {
                    cells.remove();
                    continue;
                }
                checkpoint.check();
                try {
                    placeBlock(cell, material, checkpoint);
                    passPlaced++;
                    cells.remove();
                } catch (ActionFailed skipped) {
                    // Try again on a later pass once neighbours exist.
                }
            }
            placed += passPlaced;
            if (passPlaced == 0) {
                break;
            }
        }
        return placed;
    }

    private boolean spansAir(Pos floor) {
        return body.main().call(() -> {
            Material there = body.live().type(floor.x(), floor.y(), floor.z());
            Material below = body.live().type(floor.x(), floor.y() - 1, floor.z());
            return !Blocks.passable(there) && !Blocks.water(there)
                && (Blocks.passable(below) || Blocks.water(below));
        });
    }

    /** Floor cell that still needs a block placed (air or fluid), not solid approach ground. */
    private boolean needsBridge(Pos floor) {
        return body.main().call(() -> {
            Material there = body.live().type(floor.x(), floor.y(), floor.z());
            return Blocks.passable(there) || Blocks.water(there);
        });
    }

    private void bridgeOne(Pos cell, Material material, int dx, int dz, Checkpoint checkpoint) {
        Pos stand = cell.offset(-dx, 1, -dz);
        try (var noPlace = body.policy().gentle()) {
            if (!mover.walk(Goal.near(stand, 1.2), checkpoint)) {
                throw new ActionFailed("could not reach the edge to bridge at " + cell);
            }
        }
        int before = body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)));
        for (int attempt = 0; attempt < 4; attempt++) {
            checkpoint.check();
            body.main().run(() -> {
                LookToward(body.player(), cell, dx, dz);
                body.helper().drive(SNEAK_STILL);
            });
            body.main().sleep(1);
            if (body.main().call(() -> place.place(cell, material))) {
                int after = body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)));
                if (after < before || spansAir(cell)) {
                    return;
                }
            }
            body.main().sleep(1);
        }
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