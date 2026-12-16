package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Receipt;
import dev.minegoon.harness.HarnessMarks;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Structures;
import dev.minegoon.world.Vision;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.StructureType;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.entity.Boat;
import org.bukkit.entity.EnderSignal;
import org.bukkit.entity.Player;
import dev.minegoon.world.Structures.Sighting;
import org.bukkit.util.Vector;

/**
 * Nether portals, eyes of ender, and the End portal — survival actions the mission agent can drive.
 * Every block change goes through normal mining or player placement; no teleports for travel.
 */
public final class WorldTravel {

    private static final int PORTAL_WAIT_TICKS = 200;
    private static final int EYE_WALK_BLOCKS = 120;
    private static final int MAX_EYE_THROWS = 24;
    private static final int STRONGHOLD_SEARCH_RADIUS = 128;
    /** Ten obsidian, no corner blocks: 4-high sides and a two-block lintel over a 2×3 opening. */
    private static final int[][] OBSIDIAN_FRAME = {
        {0, 0}, {0, 1}, {0, 2}, {0, 3},
        {3, 0}, {3, 1}, {3, 2}, {3, 3},
        {1, 3}, {2, 3},
    };

    private final Body body;
    private final Mover mover;
    private final Pickup pickup;
    private final Vision vision;
    private final Structures structures;
    private final Helper helper;
    private final Miner miner;

    public WorldTravel(Body body, Mover mover, Pickup pickup, Vision vision, Structures structures, Helper helper,
                       Miner miner) {
        this.body = body;
        this.mover = mover;
        this.pickup = pickup;
        this.vision = vision;
        this.structures = structures;
        this.helper = helper;
        this.miner = miner;
    }

    /** Clears space, places a minimum 10-obsidian frame, lights it, and walks in until the helper is in the Nether. */
    public void buildNetherPortal() {
        if (body.main().call(() -> body.player().getWorld().getEnvironment() == Environment.NETHER)) {
            HarnessMarks.milestone(helper, "nether");
            return;
        }
        int need = OBSIDIAN_FRAME.length;
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.OBSIDIAN))) < need) {
            throw new ActionFailed("needs " + need + " obsidian in inventory");
        }
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.FLINT_AND_STEEL))) < 1) {
            throw new ActionFailed("has no flint and steel to light the portal");
        }
        Pos anchor = body.main().call(() -> frameAnchor());
        clearForFrame(anchor);
        for (int[] cell : OBSIDIAN_FRAME) {
            Pos spot = anchor.offset(cell[0], cell[1], 0);
            placeObsidianAt(spot);
            int left = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.OBSIDIAN)));
            if (left < 0) {
                throw new ActionFailed("obsidian count went negative after placing at " + spot);
            }
            if (body.main().call(() -> spot.block(body.player().getWorld()).getType() != Material.OBSIDIAN)) {
                throw new ActionFailed("obsidian not placed at " + spot + " (" + left + " left in inventory)");
            }
        }
        lightPortal(anchor);
        walkThroughNetherPortal(anchor);
        waitForDimension(Environment.NETHER, PORTAL_WAIT_TICKS);
    }

    /** Throws eyes of ender, walks toward where they fly, and keeps going until a stronghold is recognised. */
    public void locateStronghold(int eyesBudget) {
        int budget = Math.max(1, Math.min(eyesBudget, MAX_EYE_THROWS));
        dismountBoat();
        for (int attempt = 0; attempt < budget; attempt++) {
            if (body.main().call(this::strongholdInSight)) {
                HarnessMarks.milestone(helper, "stronghold");
                return;
            }
            Vector toward = body.main().call(this::throwEye);
            if (toward == null) {
                throw new ActionFailed("has no eyes of ender left to throw");
            }
            walkToward(toward, EYE_WALK_BLOCKS);
            body.main().sleep(20);
            pickupNearbyEyes();
        }
        if (body.main().call(this::strongholdInSight)) {
            HarnessMarks.milestone(helper, "stronghold");
            return;
        }
        throw new ActionFailed("used " + budget + " eyes without finding a stronghold");
    }

    /** Walks to the portal room, fills empty end portal frames with eyes, and walks into the portal. */
    public void enterEnd(int eyesToSpend) {
        navigateToEndPortal();
        body.main().run(() -> {
            Player player = body.player();
            int placed = fillPortalFrames(player, eyesToSpend);
            if (placed == 0) {
                throw new ActionFailed("found no empty end portal frames in reach");
            }
        });
        walkIntoEndPortal();
        waitForDimension(Environment.THE_END, PORTAL_WAIT_TICKS);
    }

    private boolean strongholdInSight() {
        return !structures.inSight(Set.of("stronghold")).isEmpty();
    }

  /**
     * Throws one eye like vanilla: it flies toward the nearest stronghold. Returns a horizontal
     * direction from watching its path, never coordinates.
     */
    private Vector throwEye() {
        Player player = body.player();
        if (!Hands.hold(player, Material.ENDER_EYE)) {
            return null;
        }
        Location eye = player.getEyeLocation();
        Location target = strongholdTarget(eye);
        if (target == null) {
            throw new ActionFailed("could not find a stronghold bearing for the eye");
        }
        if (Hands.remove(player, ItemSet.of(Material.ENDER_EYE), 1) < 1) {
            return null;
        }
        EnderSignal signal = player.getWorld().spawn(eye, EnderSignal.class, spawned -> {
            spawned.setTargetLocation(target, false);
            spawned.setDropItem(true);
        });
        Vector toward = target.toVector().subtract(eye.toVector()).normalize().multiply(1.2);
        signal.setVelocity(toward);
        Location previous = signal.getLocation().clone();
        Vector travel = null;
        for (int tick = 0; tick < 80; tick++) {
            body.main().sleep(1);
            Location now = signal.getLocation();
            Vector delta = now.toVector().subtract(previous.toVector());
            if (delta.lengthSquared() > 1e-4) {
                travel = new Vector(delta.getX(), 0, delta.getZ());
                if (travel.lengthSquared() > 1e-6) {
                    travel.normalize();
                }
            }
            previous = now.clone();
            if (!signal.isValid() || signal.isDead()) {
                break;
            }
        }
        if (travel == null || travel.lengthSquared() < 1e-6) {
            travel = eye.getDirection().setY(0);
            if (travel.lengthSquared() < 1e-6) {
                travel = new Vector(0, 0, 1);
            } else {
                travel.normalize();
            }
        }
        return travel;
    }

    /** Stronghold location for the thrown entity only; never shown to the model or player. */
    private Location strongholdTarget(Location from) {
        World world = from.getWorld();
        StructureType type = StructureType.STRONGHOLD;
        Location found = world.locateNearestStructure(from, type, STRONGHOLD_SEARCH_RADIUS, false);
        return found == null ? null : found.clone();
    }

    private void pickupNearbyEyes() {
        Pos here = body.main().call(() -> Pos.of(body.player().getLocation()));
        pickup.collect(here, 8, Checkpoint.NONE);
    }

    private void walkToward(Vector direction, int blocks) {
        dismountBoat();
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.getX(), direction.getZ()));
        body.main().run(() -> FakePlayer.face(body.player(), yaw, 0));
        Pos here = body.main().call(() -> Pos.of(body.player().getLocation()));
        int dx = (int) Math.round(direction.getX() * blocks);
        int dz = (int) Math.round(direction.getZ() * blocks);
        if (dx == 0 && dz == 0) {
            dz = Math.min(blocks, 48);
        }
        Pos target = here.offset(dx, 0, dz);
        mover.walk(Goal.near(target, 2.5), Checkpoint.NONE);
    }

    private void dismountBoat() {
        body.main().run(() -> {
            Player player = body.player();
            if (player.getVehicle() instanceof Boat) {
                player.leaveVehicle();
            }
        });
    }

    /** Paths toward end portal frames, or the stronghold, until frames are in reach. */
    private void navigateToEndPortal() {
        Set<Material> frames = EnumSet.of(Material.END_PORTAL_FRAME);
        for (int round = 0; round < 240; round++) {
            List<Pos> nearby = body.main().call(() -> vision.blocks(frames, 10, candidate -> true));
            if (!nearby.isEmpty()) {
                return;
            }
            List<Pos> seen = body.main().call(() -> vision.blocks(frames, 64, candidate -> true));
            if (!seen.isEmpty()) {
                Pos target = seen.getFirst();
                if (mover.walk(Goal.near(target, 3), Checkpoint.NONE)) {
                    continue;
                }
            }
            List<Sighting> strongholds = body.main().call(() -> structures.inSight(Set.of("stronghold")));
            if (!strongholds.isEmpty()) {
                Pos toward = strongholds.getFirst().at();
                if (mover.walk(Goal.near(toward, 6), Checkpoint.NONE)) {
                    continue;
                }
            }
            body.main().sleep(20);
        }
        throw new ActionFailed("could not reach the end portal room");
    }

    private void waitForDimension(Environment environment, int maxTicks) {
        for (int waited = 0; waited < maxTicks; waited += 5) {
            if (body.main().call(() -> body.player().getWorld().getEnvironment() == environment)) {
                return;
            }
            body.main().sleep(5);
        }
        throw new ActionFailed("did not reach " + environment.name().toLowerCase() + " in time");
    }

    private Pos frameAnchor() {
        Player player = body.player();
        Pos feet = Pos.of(player.getLocation());
        int x = feet.x() + 1;
        int y = feet.y();
        int z = feet.z();
        return new Pos(x, y, z);
    }

    private void clearForFrame(Pos anchor) {
        List<Pos> toMine = new ArrayList<>();
        for (int dy = 0; dy <= 4; dy++) {
            for (int dx = 0; dx <= 3; dx++) {
                Pos cell = anchor.offset(dx, dy, 0);
                toMine.add(cell);
                toMine.add(cell.offset(0, 0, -1));
                toMine.add(cell.offset(0, 0, 1));
            }
        }
        for (Pos cell : toMine) {
            Material type = body.main().call(() -> cell.block(body.player().getWorld()).getType());
            if (Blocks.passable(type) || type == Material.BEDROCK) {
                continue;
            }
            Receipt result = miner.mine(cell);
            if (result.confirmed()) {
                continue;
            }
            if (body.main().call(() -> Blocks.passable(cell.block(body.player().getWorld()).getType()))) {
                continue;
            }
            throw new ActionFailed("could not clear " + cell + " for the portal: " + result.observed());
        }
    }

    private void placeObsidianAt(Pos cell) {
        Material there = body.main().call(() -> cell.block(body.player().getWorld()).getType());
        if (there == Material.OBSIDIAN) {
            return;
        }
        if (!Blocks.passable(there)) {
            Receipt dug = miner.mine(cell);
            if (!dug.confirmed() && !body.main().call(() -> Blocks.passable(cell.block(body.player().getWorld()).getType()))) {
                throw new ActionFailed("could not clear " + cell + " before placing obsidian");
            }
        }
        int before = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.OBSIDIAN)));
        if (before < 1) {
            throw new ActionFailed("obsidian ran out before placing at " + cell);
        }
        boolean placed = body.main().call(() -> placeObsidianBlock(cell));
        if (!placed) {
            throw new ActionFailed("could not place obsidian at " + cell);
        }
        int after = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.OBSIDIAN)));
        if (after >= before) {
            throw new ActionFailed("obsidian was not consumed placing at " + cell);
        }
        if (body.main().call(() -> cell.block(body.player().getWorld()).getType() != Material.OBSIDIAN)) {
            throw new ActionFailed("obsidian missing at " + cell + " after placement");
        }
        body.main().run(() -> body.policy().recordPlaced(cell.block(body.player().getWorld())));
    }

    /** Main thread: place one obsidian against an adjacent solid face. */
    private boolean placeObsidianBlock(Pos cell) {
        Player player = body.player();
        World world = player.getWorld();
        if (!Hands.hold(player, Material.OBSIDIAN)) {
            return false;
        }
        if (!Blocks.passable(cell.block(world).getType())) {
            return false;
        }
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN, BlockFace.UP};
        for (BlockFace face : faces) {
            Block support = world.getBlockAt(cell.x() - face.getModX(), cell.y() - face.getModY(), cell.z() - face.getModZ());
            if (!support.getType().isSolid()) {
                continue;
            }
            BlockFace toward = support.getFace(cell.block(world));
            if (toward == null) {
                continue;
            }
            Look.at(player, cell.feet(world).add(0.5, 0.5, 0.5));
            if (FakePlayer.useOn(player, support, toward) && cell.block(world).getType() == Material.OBSIDIAN) {
                player.swingMainHand();
                return true;
            }
        }
        return false;
    }

    private void lightPortal(Pos anchor) {
        body.main().run(() -> {
            Player player = body.player();
            if (!Hands.hold(player, Material.FLINT_AND_STEEL)) {
                throw new ActionFailed("could not hold flint and steel");
            }
            Block interior = player.getWorld().getBlockAt(anchor.x() + 1, anchor.y() + 1, anchor.z());
            Block floor = player.getWorld().getBlockAt(anchor.x() + 1, anchor.y(), anchor.z());
            Look.at(player, interior.getLocation().add(0.5, 0.5, 0.5));
            if (!FakePlayer.useOn(player, floor, BlockFace.UP) && !FakePlayer.useOn(player, interior, BlockFace.UP)) {
                throw new ActionFailed("flint and steel did not light the portal");
            }
        });
        body.main().sleep(10);
    }

    private void walkThroughNetherPortal(Pos anchor) {
        Pos inside = anchor.offset(1, 1, 0);
        mover.walk(Goal.near(inside, 0.6), Checkpoint.NONE);
        for (int waited = 0; waited < PORTAL_WAIT_TICKS; waited += 5) {
            if (body.main().call(() -> body.player().getWorld().getEnvironment() == Environment.NETHER)) {
                return;
            }
            body.main().sleep(5);
        }
    }

    private void walkIntoEndPortal() {
        body.main().sleep(40);
        Set<Material> portal = EnumSet.of(Material.END_PORTAL);
        for (int waited = 0; waited < PORTAL_WAIT_TICKS; waited += 5) {
            if (body.main().call(() -> body.player().getWorld().getEnvironment() == Environment.THE_END)) {
                return;
            }
            List<Pos> blocks = body.main().call(() -> vision.blocks(portal, 16, candidate -> true));
            if (!blocks.isEmpty()) {
                Pos target = blocks.get(0);
                mover.walk(Goal.near(target, 0.5), Checkpoint.NONE);
            }
            body.main().sleep(5);
        }
    }

    private int fillPortalFrames(Player player, int budget) {
        int left = budget;
        Set<Material> frames = EnumSet.of(Material.END_PORTAL_FRAME);
        List<Pos> seen = vision.blocks(frames, 32, candidate -> true);
        for (Pos pos : seen) {
            if (left <= 0) {
                break;
            }
            Block block = pos.block(player.getWorld());
            if (!(block.getBlockData() instanceof EndPortalFrame frame) || frame.hasEye()) {
                continue;
            }
            if (!Hands.hold(player, Material.ENDER_EYE)) {
                break;
            }
            Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
            if (FakePlayer.useOn(player, block, BlockFace.UP)) {
                left--;
            }
        }
        return budget - left;
    }
}