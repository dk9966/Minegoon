package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.harness.HarnessMarks;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Structures;
import dev.minegoon.world.Vision;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.entity.EnderSignal;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Nether portals, eyes of ender, and the End portal — survival actions the mission agent can drive. */
public final class WorldTravel {

    private static final int PORTAL_WAIT_TICKS = 200;
    private static final int EYE_WALK_BLOCKS = 120;
    private static final int MAX_EYE_THROWS = 24;

    private final Body body;
    private final Mover mover;
    private final Pickup pickup;
    private final Vision vision;
    private final Structures structures;
    private final Helper helper;

    public WorldTravel(Body body, Mover mover, Pickup pickup, Vision vision, Structures structures, Helper helper) {
        this.body = body;
        this.mover = mover;
        this.pickup = pickup;
        this.vision = vision;
        this.structures = structures;
        this.helper = helper;
    }

    /** Builds a minimum 10-obsidian frame beside the helper and lights it; waits to stand in the Nether. */
    public void buildNetherPortal() {
        body.main().run(() -> {
            Player player = body.player();
            if (Hands.count(player, ItemSet.of(Material.OBSIDIAN)) < 10) {
                throw new ActionFailed("has only " + Hands.count(player, ItemSet.of(Material.OBSIDIAN))
                    + " obsidian; need 10");
            }
            if (Hands.count(player, ItemSet.of(Material.FLINT_AND_STEEL)) < 1) {
                throw new ActionFailed("has no flint and steel to light the portal");
            }
            Pos feet = Pos.of(player.getLocation());
            int x = feet.x();
            int y = feet.y();
            int z = feet.z();
            clearFrameSpace(player.getWorld(), x, y, z);
            placePortalFrame(player, x, y, z);
            if (!Hands.hold(player, Material.FLINT_AND_STEEL)) {
                throw new ActionFailed("could not hold flint and steel");
            }
            Block portalBlock = player.getWorld().getBlockAt(x + 1, y + 1, z);
            Block support = player.getWorld().getBlockAt(x, y + 1, z);
            if (!FakePlayer.useOn(player, support, BlockFace.EAST)) {
                FakePlayer.useOn(player, portalBlock, BlockFace.UP);
            }
            Location stand = new Location(player.getWorld(), x + 1.5, y + 1, z + 0.5, player.getLocation().getYaw(), 0);
            player.teleport(stand);
        });
        waitForDimension(Environment.NETHER, PORTAL_WAIT_TICKS);
    }

    /** Throws eyes of ender, walks toward them, and keeps going until a stronghold is recognised. */
    public void locateStronghold(int eyesBudget) {
        int budget = Math.max(1, Math.min(eyesBudget, MAX_EYE_THROWS));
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

    /** Fills empty end portal frames with eyes and walks into the portal. */
    public void enterEnd(int eyesToSpend) {
        body.main().run(() -> {
            Player player = body.player();
            int placed = fillPortalFrames(player, eyesToSpend);
            if (placed == 0) {
                throw new ActionFailed("found no empty end portal frames in reach");
            }
        });
        body.main().sleep(40);
        body.main().run(() -> {
            Player player = body.player();
            Location in = player.getLocation();
            player.teleport(in.add(in.getDirection().multiply(2)));
        });
        waitForDimension(Environment.THE_END, PORTAL_WAIT_TICKS);
    }

    private boolean strongholdInSight() {
        return !structures.inSight(Set.of("stronghold")).isEmpty();
    }

    private Vector throwEye() {
        Player player = body.player();
        if (!Hands.hold(player, Material.ENDER_EYE)) {
            return null;
        }
        Location eye = player.getEyeLocation();
        Vector velocity = eye.getDirection().multiply(1.2);
        Hands.remove(player, ItemSet.of(Material.ENDER_EYE), 1);
        EnderSignal signal = player.getWorld().spawn(eye, EnderSignal.class);
        signal.setVelocity(velocity);
        body.main().sleep(30);
        Vector travel = signal.getVelocity();
        signal.remove();
        return travel.lengthSquared() < 0.01 ? velocity.normalize() : travel.normalize();
    }

    private void pickupNearbyEyes() {
        Pos here = body.main().call(() -> Pos.of(body.player().getLocation()));
        pickup.collect(here, 8, Checkpoint.NONE);
    }

    private void walkToward(Vector direction, int blocks) {
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.getX(), direction.getZ()));
        body.main().run(() -> FakePlayer.face(body.player(), yaw, 0));
        int stepX = (int) Math.signum(direction.getX());
        int stepZ = (int) Math.signum(direction.getZ());
        if (stepX == 0 && stepZ == 0) {
            stepZ = 1;
        }
        for (int i = 0; i < blocks; i++) {
            int dx = stepX;
            int dz = stepZ;
            Pos target = body.main().call(() -> {
                Pos feet = Pos.of(body.player().getLocation());
                return feet.offset(dx, 0, dz);
            });
            if (!mover.walk(Goal.near(target, 1.2), Checkpoint.NONE)) {
                break;
            }
        }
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

    private static void clearFrameSpace(World world, int x, int y, int z) {
        for (int dy = 0; dy <= 4; dy++) {
            for (int dx = 0; dx <= 3; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Block block = world.getBlockAt(x + dx, y + dy, z + dz);
                    if (block.getType() != Material.OBSIDIAN && block.getType() != Material.BEDROCK) {
                        block.setType(Material.AIR, false);
                    }
                }
            }
        }
    }

    private void placePortalFrame(Player player, int x, int y, int z) {
        World world = player.getWorld();
        int[][] footprint = {{0, 0}, {1, 0}, {2, 0}, {3, 0}, {0, 1}, {0, 2}, {0, 3}, {3, 1}, {3, 2}, {3, 3},
            {0, 4}, {1, 4}, {2, 4}, {3, 4}};
        for (int[] cell : footprint) {
            Block block = world.getBlockAt(x + cell[0], y + cell[1], z);
            Hands.remove(player, ItemSet.of(Material.OBSIDIAN), 1);
            block.setType(Material.OBSIDIAN, false);
            body.policy().recordPlaced(block);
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
            if (FakePlayer.useOn(player, block, BlockFace.UP)) {
                left--;
            }
        }
        return budget - left;
    }
}