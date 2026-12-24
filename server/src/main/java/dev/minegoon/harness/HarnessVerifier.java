package dev.minegoon.harness;

import dev.minegoon.spawn.Helper;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.BridgeEvidence;
import dev.minegoon.world.FarmlandHydration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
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

    private static final int SHELTER_HEIGHT = 3;
    private static final int[] SHELTER_RADII = {2, 3};
    private static final int FOLLOW_RADIUS = 12;
    private static final int DEFEND_RADIUS = 16;
    private static final double MIN_FOLLOW_PATH = 24;
    private static final int MIN_NEAR_PATROL_SAMPLES = 3;
    private static final int CROP_HORIZ = 8;
    private static final int CROP_VERT = 4;
    private static final int MIN_FARMLAND = 4;
    private static final int MIN_MOIST = 3;
    private static final int MIN_CROPS = 4;

    private HarnessVerifier() {
    }

    /** Read-only blocks for unit tests and {@link World} scans. */
    public interface BlockProbe {
        Material type(int x, int y, int z);

        BlockData data(int x, int y, int z);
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
        World world = player.getWorld();
        BlockProbe probe = worldProbe(world);
        int ax = anchor.getBlockX();
        int ay = anchor.getBlockY();
        int az = anchor.getBlockZ();
        List<String> errors = switch (id) {
            case "starter_shelter" -> shelterErrors(probe, ax, ay, az);
            case "gap_bridge" -> bridgeErrors(probe, ax, ay, az);
            case "crop_plot" -> cropErrors(probe, ax, ay, az);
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

    static List<String> shelterErrors(BlockProbe world, int ax, int ay, int az) {
        ShelterScan best = null;
        for (int baseDy = -2; baseDy <= 1; baseDy++) {
            int floorY = ay + baseDy;
            for (int shiftX = -3; shiftX <= 3; shiftX++) {
                for (int shiftZ = -3; shiftZ <= 3; shiftZ++) {
                    int cx = ax + shiftX;
                    int cz = az + shiftZ;
                    for (int radius : SHELTER_RADII) {
                        ShelterScan scan = scanShelter(world, cx, floorY, cz, radius, SHELTER_HEIGHT);
                        if (scan.errors().isEmpty()) {
                            return List.of();
                        }
                        if (preferShelterScan(scan, best)) {
                            best = scan;
                        }
                    }
                }
            }
        }
        return best == null ? List.of("no shelter candidate near anchor") : best.errors();
    }

    record ShelterScan(List<String> errors, int walls, int roof, int interiorAir) {
        int structureScore() {
            return walls + roof;
        }
    }

    static boolean preferShelterScan(ShelterScan scan, ShelterScan best) {
        if (best == null) {
            return true;
        }
        if (scan.errors().size() < best.errors().size()) {
            return true;
        }
        if (scan.errors().size() > best.errors().size()) {
            return false;
        }
        if (scan.structureScore() != best.structureScore()) {
            return scan.structureScore() > best.structureScore();
        }
        return scan.interiorAir() > best.interiorAir();
    }

    static List<String> shelterAt(BlockProbe world, int cx, int floorY, int cz, int radius, int height) {
        return scanShelter(world, cx, floorY, cz, radius, height).errors();
    }

    static ShelterScan scanShelter(BlockProbe world, int cx, int floorY, int cz, int radius, int height) {
        int walls = 0;
        int roof = 0;
        int interiorAir = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
                for (int dy = 0; dy < height; dy++) {
                    Material type = world.type(cx + dx, floorY + dy, cz + dz);
                    if (edge && dy < height - 1) {
                        if (solidWall(type)) {
                            walls++;
                        }
                    } else if (!edge && dy < height - 1) {
                        if (openCell(type)) {
                            interiorAir++;
                        }
                    } else if (dy == height - 1 && solidWall(type)) {
                        roof++;
                    }
                }
            }
        }
        List<String> errors = new ArrayList<>();
        int perimeter = (radius * 2 + 1) * 4 - 4;
        int minWalls = perimeter * (height - 1) - 2;
        int inner = (radius * 2 - 1) * (radius * 2 - 1) * (height - 1);
        if (walls < minWalls * 0.75) {
            errors.add("walls " + walls + " need at least ~" + minWalls + " (r=" + radius + ")");
        }
        if (roof < (radius * 2 + 1) * (radius * 2 + 1) * 0.6) {
            errors.add("roof coverage " + roof + " (r=" + radius + ")");
        }
        if (interiorAir < inner * 0.5) {
            errors.add("interior air " + interiorAir + " of " + inner + " (r=" + radius + ")");
        }
        return new ShelterScan(errors, walls, roof, interiorAir);
    }

    static boolean openCell(Material type) {
        if (type == Material.AIR) {
            return true;
        }
        try {
            return Blocks.passable(type) || Blocks.water(type);
        } catch (Throwable registryUnavailable) {
            return type == Material.CAVE_AIR || type == Material.VOID_AIR || type == Material.WATER;
        }
    }

    static boolean solidDeck(Material type) {
        if (type == Material.AIR) {
            return false;
        }
        try {
            return !Blocks.passable(type) && !Blocks.water(type);
        } catch (Throwable registryUnavailable) {
            return type != Material.CAVE_AIR && type != Material.VOID_AIR && type != Material.WATER;
        }
    }

    static boolean solidWall(Material type) {
        if (openCell(type)) {
            return false;
        }
        try {
            return Tag.PLANKS.isTagged(type) || Tag.LOGS.isTagged(type) || type == Material.COBBLESTONE
                || type == Material.STONE || type == Material.DIRT || Tag.WOOL.isTagged(type)
                || type.name().endsWith("_DOOR") || type.name().endsWith("_TRAPDOOR");
        } catch (Throwable registryUnavailable) {
            String name = type.name();
            return name.endsWith("_PLANKS") || name.endsWith("_LOG") || type == Material.COBBLESTONE
                || type == Material.STONE || type == Material.DIRT
                || name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR");
        }
    }

    /** Solid deck blocks spanning open air near the trip anchor (any cardinal, offset lip). */
    static List<String> bridgeErrors(BlockProbe probe, int ax, int ay, int az) {
        int overAir = BridgeEvidence.maxDeckSpansOverAir(asReader(probe), ax, ay, az);
        if (overAir >= 2) {
            return List.of();
        }
        return List.of("bridge does not span open air (overAir=" + overAir + ")");
    }

    private static BlockReader asReader(BlockProbe probe) {
        return new BlockReader() {
            @Override
            public String world() {
                return "harness";
            }

            @Override
            public Material type(int x, int y, int z) {
                return probe.type(x, y, z);
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return probe.data(x, y, z);
            }
        };
    }

    static List<String> cropErrors(BlockProbe world, int ax, int ay, int az) {
        int farmland = 0;
        int crops = 0;
        int moist = 0;
        for (int dx = -CROP_HORIZ; dx <= CROP_HORIZ; dx++) {
            for (int dz = -CROP_HORIZ; dz <= CROP_HORIZ; dz++) {
                for (int dy = -CROP_VERT; dy <= CROP_VERT; dy++) {
                    int x = ax + dx;
                    int y = ay + dy;
                    int z = az + dz;
                    if (world.type(x, y, z) != Material.FARMLAND) {
                        continue;
                    }
                    farmland++;
                    boolean wet = FarmlandHydration.moist(asReader(world), x, y, z);
                    if (wet) {
                        moist++;
                    }
                    Material above = world.type(x, y + 1, z);
                    if (isCrop(above)) {
                        crops++;
                    }
                }
            }
        }
        List<String> errors = new ArrayList<>();
        if (farmland < MIN_FARMLAND) {
            errors.add("farmland " + farmland + " need " + MIN_FARMLAND);
        }
        if (moist < MIN_MOIST) {
            errors.add("moist farmland " + moist);
        }
        if (crops < MIN_CROPS) {
            errors.add("crop blocks " + crops + " need " + MIN_CROPS);
        }
        return errors;
    }

    private static boolean isCrop(Material type) {
        if (type == Material.WHEAT || type == Material.CARROTS || type == Material.POTATOES
            || type == Material.BEETROOTS) {
            return true;
        }
        try {
            return Tag.CROPS.isTagged(type);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    private static BlockProbe worldProbe(World world) {
        return new BlockProbe() {
            @Override
            public Material type(int x, int y, int z) {
                return world.getBlockAt(x, y, z).getType();
            }

            @Override
            public BlockData data(int x, int y, int z) {
                return world.getBlockAt(x, y, z).getBlockData();
            }
        };
    }

    /** True when follow_anchor harness metrics would pass at trip end (lab trips only). */
    public static boolean followAnchorMet(Player player) {
        if (!HarnessLab.patrolActive()) {
            return false;
        }
        Location anchor = HarnessLab.tripAnchor();
        if (anchor == null || player == null || anchor.getWorld() != player.getWorld()) {
            return false;
        }
        return followErrors(player, anchor).isEmpty();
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
        Double patrolDistance = dev.minegoon.world.WorldLocations.distanceOrNull(player.getLocation(), patrol);
        if (patrol != null && patrolDistance != null && patrolDistance > FOLLOW_RADIUS) {
            errors.add("ended " + Math.round(patrolDistance) + " blocks from moving marker");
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