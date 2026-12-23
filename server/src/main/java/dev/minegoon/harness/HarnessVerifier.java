package dev.minegoon.harness;

import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;

/**
 * Lab-only structural checks for general benchmark tasks. On success the helper
 * On success {@link HarnessMarks#check} logs {@code [harness] check:<id>} to the server
 * log only (not player chat) — same trust rules as milestones.
 */
public final class HarnessVerifier {

    private static final int SHELTER_RADIUS = 3;
    private static final int SHELTER_HEIGHT = 3;
    private static final int BRIDGE_LEN = 5;
    private static final int FOLLOW_RADIUS = 12;
    private static final int DEFEND_RADIUS = 16;
    private static final double MIN_FOLLOW_PATH = 24;
    private static final int MIN_NEAR_PATROL_SAMPLES = 3;

    private HarnessVerifier() {
    }

    /** Runs one check; emits chat on success. Returns errors on failure. */
    public static List<String> run(Helper helper, String id, Location anchor) {
        Player player = helper.player();
        if (player == null) {
            return List.of("helper not in world");
        }
        if (anchor == null) {
            anchor = player.getLocation();
        }
        List<String> errors = switch (id) {
            case "starter_shelter" -> shelterErrors(player.getWorld(), anchor);
            case "gap_bridge" -> bridgeErrors(player.getWorld(), anchor);
            case "crop_plot" -> cropErrors(player.getWorld(), anchor);
            case "follow_anchor" -> followErrors(player, anchor);
            case "hostile_cleared" -> hostileErrors(player, anchor);
            case "deliver_logs" -> deliverErrors(player, anchor);
            default -> List.of("unknown harness check " + id);
        };
        if (errors.isEmpty()) {
            HarnessMarks.check(helper, id);
        }
        return errors;
    }

    private static List<String> shelterErrors(World world, Location anchor) {
        int ax = anchor.getBlockX();
        int ay = anchor.getBlockY();
        int az = anchor.getBlockZ();
        List<String> errors = new ArrayList<>();
        int walls = 0;
        int roof = 0;
        int interiorAir = 0;
        for (int dx = -SHELTER_RADIUS; dx <= SHELTER_RADIUS; dx++) {
            for (int dz = -SHELTER_RADIUS; dz <= SHELTER_RADIUS; dz++) {
                boolean edge = Math.abs(dx) == SHELTER_RADIUS || Math.abs(dz) == SHELTER_RADIUS;
                for (int dy = 0; dy < SHELTER_HEIGHT; dy++) {
                    Block block = world.getBlockAt(ax + dx, ay + dy, az + dz);
                    Material type = block.getType();
                    if (edge && dy < SHELTER_HEIGHT - 1) {
                        if (solidWall(type)) {
                            walls++;
                        }
                    } else if (!edge && dy < SHELTER_HEIGHT - 1) {
                        if (Blocks.passable(type) || type == Material.AIR) {
                            interiorAir++;
                        }
                    } else if (dy == SHELTER_HEIGHT - 1 && solidWall(type)) {
                        roof++;
                    }
                }
            }
        }
        int perimeter = (SHELTER_RADIUS * 2 + 1) * 4 - 4;
        int minWalls = perimeter * (SHELTER_HEIGHT - 1) - 2;
        int inner = (SHELTER_RADIUS * 2 - 1) * (SHELTER_RADIUS * 2 - 1) * (SHELTER_HEIGHT - 1);
        if (walls < minWalls * 0.75) {
            errors.add("walls " + walls + " need at least ~" + minWalls);
        }
        if (roof < (SHELTER_RADIUS * 2 + 1) * (SHELTER_RADIUS * 2 + 1) * 0.6) {
            errors.add("roof coverage " + roof);
        }
        if (interiorAir < inner * 0.5) {
            errors.add("interior air " + interiorAir + " of " + inner);
        }
        return errors;
    }

    private static boolean solidWall(Material type) {
        if (type.isAir() || Blocks.passable(type) || Blocks.water(type)) {
            return false;
        }
        return Tag.PLANKS.isTagged(type) || Tag.LOGS.isTagged(type) || type == Material.COBBLESTONE
            || type == Material.STONE || type == Material.DIRT || Tag.WOOL.isTagged(type)
            || type.name().endsWith("_DOOR") || type.name().endsWith("_TRAPDOOR");
    }

    /** A bridge of solid blocks spanning air along +X from the anchor. */
    private static List<String> bridgeErrors(World world, Location anchor) {
        int ax = anchor.getBlockX();
        int ay = anchor.getBlockY();
        int az = anchor.getBlockZ();
        int floorY = ay - 1;
        int solid = 0;
        int overAir = 0;
        for (int dx = 1; dx <= BRIDGE_LEN; dx++) {
            Material floor = world.getBlockAt(ax + dx, floorY, az).getType();
            Material below = world.getBlockAt(ax + dx, floorY - 1, az).getType();
            if (!Blocks.passable(floor) && !Blocks.water(floor)) {
                solid++;
                if (Blocks.passable(below) || Blocks.water(below)) {
                    overAir++;
                }
            }
        }
        List<String> errors = new ArrayList<>();
        if (solid < BRIDGE_LEN - 1) {
            errors.add("bridge blocks " + solid + " need " + (BRIDGE_LEN - 1));
        }
        if (overAir < 2) {
            errors.add("bridge does not span open air (overAir=" + overAir + ")");
        }
        return errors;
    }

    private static List<String> cropErrors(World world, Location anchor) {
        int ax = anchor.getBlockX();
        int ay = anchor.getBlockY();
        int az = anchor.getBlockZ();
        int soilY = ay - 1;
        int farmland = 0;
        int crops = 0;
        int moist = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                Block block = world.getBlockAt(ax + dx, soilY, az + dz);
                if (block.getType() == Material.FARMLAND) {
                    farmland++;
                    if (block.getBlockData() instanceof Farmland farm && farm.getMoisture() > 0) {
                        moist++;
                    }
                    Material above = world.getBlockAt(ax + dx, ay, az + dz).getType();
                    if (above == Material.WHEAT || above == Material.CARROTS || above == Material.POTATOES
                        || above == Material.BEETROOTS) {
                        crops++;
                    }
                }
            }
        }
        List<String> errors = new ArrayList<>();
        if (farmland < 4) {
            errors.add("farmland " + farmland + " need 4");
        }
        if (moist < 3) {
            errors.add("moist farmland " + moist);
        }
        if (crops < 4) {
            errors.add("crop blocks " + crops + " need 4");
        }
        return errors;
    }

    /** Followed a moving patrol marker and moved a real distance, not standing still. */
    private static List<String> followErrors(Player player, Location anchor) {
        List<String> errors = new ArrayList<>();
        if (!HarnessLab.patrolActive()) {
            errors.add("harness patrol marker not configured");
            return errors;
        }
        if (HarnessLab.pathBlocks() < MIN_FOLLOW_PATH) {
            errors.add("moved only " + Math.round(HarnessLab.pathBlocks()) + " blocks, need at least "
                + (int) MIN_FOLLOW_PATH);
        }
        if (HarnessLab.nearPatrolSamples() < MIN_NEAR_PATROL_SAMPLES) {
            errors.add("near moving marker only " + HarnessLab.nearPatrolSamples() + " samples, need "
                + MIN_NEAR_PATROL_SAMPLES);
        }
        Location patrol = HarnessLab.patrolLocation(player.getWorld());
        if (patrol != null && player.getLocation().distance(patrol) > FOLLOW_RADIUS) {
            errors.add("ended " + Math.round(player.getLocation().distance(patrol)) + " blocks from moving marker");
        }
        return errors;
    }

    /** Real item drops from bring_back/deliver at the trip anchor, not a spoofable chat line. */
    private static List<String> deliverErrors(Player player, Location anchor) {
        List<String> errors = new ArrayList<>();
        if (HarnessLab.deliverMaterial() == null) {
            errors.add("deliver benchmark not configured in trip harness");
            return errors;
        }
        int radius = HarnessLab.deliverRadius();
        int need = HarnessLab.deliverNeed();
        int dropped = HarnessLab.countTaggedDeliveries(player.getWorld(), anchor, radius);
        if (dropped < need) {
            errors.add("tagged deliveries " + dropped + " need " + need + " "
                + HarnessLab.deliverMaterial().name().toLowerCase(Locale.ROOT) + " at anchor");
        }
        if (player.getLocation().distance(anchor) > radius) {
            errors.add("ended " + Math.round(player.getLocation().distance(anchor))
                + " blocks from delivery anchor (radius " + radius + ")");
        }
        return errors;
    }

    /** Killed harness-spawned hostiles, not an empty night with no mobs. */
    private static List<String> hostileErrors(Player helper, Location anchor) {
        World world = helper.getWorld();
        List<String> errors = new ArrayList<>();
        if (HarnessLab.hostilesSpawned() < 1) {
            errors.add("no harness hostiles were spawned in setup");
            return errors;
        }
        if (HarnessLab.hostilesKilled() < HarnessLab.hostilesSpawned()) {
            errors.add("killed " + HarnessLab.hostilesKilled() + " of " + HarnessLab.hostilesSpawned()
                + " harness hostiles");
        }
        if (helper.getLocation().distance(anchor) > DEFEND_RADIUS) {
            errors.add("ended " + Math.round(helper.getLocation().distance(anchor))
                + " blocks from defended anchor (radius " + DEFEND_RADIUS + ")");
        }
        for (Entity entity : world.getNearbyEntities(anchor, 16, 8, 16)) {
            if (entity instanceof Monster monster && !monster.isDead() && HarnessLab.isHarnessMob(monster)) {
                errors.add("harness hostile still alive near anchor");
                break;
            }
        }
        return errors;
    }
}