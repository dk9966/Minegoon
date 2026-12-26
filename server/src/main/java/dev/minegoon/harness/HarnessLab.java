package dev.minegoon.harness;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.minegoon.spawn.Helper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Lab-only moving patrol marker, movement stats, and tagged hostile spawns for harness checks. */
public final class HarnessLab {

    private static final double NEAR_PATROL = 8;
    private static final int PATROL_INTERVAL_TICKS = 50;
    private static final int TRACK_INTERVAL_TICKS = 10;

    private static JavaPlugin plugin;
    private static Location anchor;
    private static UUID patrolId;
    private static List<Location> patrolPoints = List.of();
    private static int patrolIndex;
    private static BukkitTask patrolTask;
    private static BukkitTask trackTask;
    private static Location lastTracked;
    private static double pathBlocks;
    private static int nearPatrolSamples;
    private static int hostilesSpawned;
    private static int hostilesKilled;
    private static Material deliverMaterial;
    private static int deliverNeed;
    private static int deliverRadius = 8;

    private HarnessLab() {
    }

    public static void install(JavaPlugin minegoon) {
        plugin = minegoon;
    }

    public static Location tripAnchor() {
        return anchor == null ? null : anchor.clone();
    }

    public static void reset() {
        cancelTasks();
        patrolId = null;
        patrolPoints = List.of();
        anchor = null;
        lastTracked = null;
        pathBlocks = 0;
        nearPatrolSamples = 0;
        hostilesSpawned = 0;
        hostilesKilled = 0;
        deliverMaterial = null;
        deliverNeed = 0;
        deliverRadius = 8;
    }

    public static void begin(Helper helper, JsonObject harness, Location tripAnchor) {
        reset();
        if (harness == null || tripAnchor == null || plugin == null) {
            return;
        }
        anchor = tripAnchor.clone();
        Player player = helper.player();
        World world = tripAnchor.getWorld();
        if (world == null || player == null) {
            return;
        }
        if (harness.has("patrol")) {
            patrolPoints = readPatrol(world, tripAnchor, harness.getAsJsonArray("patrol"));
            if (!patrolPoints.isEmpty()) {
                ArmorStand marker = world.spawn(tripAnchor, ArmorStand.class, stand -> {
                    stand.setCustomName("Harness marker");
                    stand.setCustomNameVisible(true);
                    stand.setGravity(false);
                    stand.setVisible(true);
                    stand.setInvulnerable(true);
                    stand.setMarker(false);
                    stand.setSmall(true);
                });
                patrolId = marker.getUniqueId();
                patrolIndex = 0;
                patrolTask = Bukkit.getScheduler().runTaskTimer(plugin, HarnessLab::advancePatrol, PATROL_INTERVAL_TICKS,
                    PATROL_INTERVAL_TICKS);
            }
        }
        if (harness.has("hostiles")) {
            for (JsonElement element : harness.getAsJsonArray("hostiles")) {
                spawnHostiles(world, tripAnchor, element.getAsJsonObject());
            }
        }
        if (harness.has("deliver")) {
            JsonObject deliver = harness.getAsJsonObject("deliver");
            String id = deliver.get("item").getAsString();
            deliverMaterial = Material.matchMaterial(id);
            if (deliverMaterial == null) {
                deliverMaterial = Material.matchMaterial(id.toUpperCase(Locale.ROOT));
            }
            deliverNeed = deliver.get("count").getAsInt();
            if (deliver.has("radius")) {
                deliverRadius = deliver.get("radius").getAsInt();
            }
        }
        lastTracked = player.getLocation().clone();
        trackTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> track(player), TRACK_INTERVAL_TICKS,
            TRACK_INTERVAL_TICKS);
    }

    public static boolean patrolActive() {
        return patrolId != null && !patrolPoints.isEmpty();
    }

    public static double pathBlocks() {
        return pathBlocks;
    }

    public static int nearPatrolSamples() {
        return nearPatrolSamples;
    }

    public static int hostilesSpawned() {
        return hostilesSpawned;
    }

    public static int hostilesKilled() {
        return hostilesKilled;
    }

    public static void recordHarnessKill() {
        hostilesKilled++;
    }

    /** Tags item entities the helper drops at the trip anchor during a deliver benchmark. */
    public static void tagDeliveryDrop(Item item, ItemStack stack) {
        if (deliverMaterial == null || anchor == null || plugin == null || stack.getType() != deliverMaterial) {
            return;
        }
        if (!item.getWorld().equals(anchor.getWorld())) {
            return;
        }
        item.getPersistentDataContainer().set(harnessDropKey(), PersistentDataType.BYTE, (byte) 1);
    }

    static int deliverNeed() {
        return deliverNeed;
    }

    static int deliverRadius() {
        return deliverRadius;
    }

    static Material deliverMaterial() {
        return deliverMaterial;
    }

    /** True when the helper tagged this drop for a co-op deliver harness check. */
    public static boolean isHarnessDrop(Item item) {
        if (plugin == null || item == null) {
            return false;
        }
        return item.getPersistentDataContainer().has(harnessDropKey(), PersistentDataType.BYTE);
    }

    public static boolean deliverBenchmarkMet(World world, Location origin) {
        return deliverMaterial != null && countTaggedDeliveries(world, origin, deliverRadius) >= deliverNeed;
    }

    static int countTaggedDeliveries(World world, Location origin, int radius) {
        if (deliverMaterial == null || origin == null || world == null) {
            return 0;
        }
        NamespacedKey key = harnessDropKey();
        int total = 0;
        for (Entity entity : world.getNearbyEntities(origin, radius, radius, radius)) {
            if (!(entity instanceof Item dropped)) {
                continue;
            }
            if (!dropped.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) {
                continue;
            }
            if (dropped.getItemStack().getType() != deliverMaterial) {
                continue;
            }
            total += dropped.getItemStack().getAmount();
        }
        return total;
    }

    public static boolean isHarnessMob(Entity entity) {
        if (plugin == null) {
            return false;
        }
        NamespacedKey key = new NamespacedKey(plugin, "harness_mob");
        return entity.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private static NamespacedKey harnessMobKey() {
        return new NamespacedKey(plugin, "harness_mob");
    }

    private static NamespacedKey harnessDropKey() {
        return new NamespacedKey(plugin, "harness_drop");
    }

  public static Location patrolLocation(World world) {
        if (patrolId == null || world == null) {
            return null;
        }
        Entity entity = Bukkit.getEntity(patrolId);
        return entity == null ? null : entity.getLocation();
    }

    private static void cancelTasks() {
        if (patrolTask != null) {
            patrolTask.cancel();
            patrolTask = null;
        }
        if (trackTask != null) {
            trackTask.cancel();
            trackTask = null;
        }
        if (patrolId != null) {
            Entity entity = Bukkit.getEntity(patrolId);
            if (entity != null) {
                entity.remove();
            }
        }
    }

    private static List<Location> readPatrol(World world, Location origin, JsonArray patrol) {
        List<Location> points = new ArrayList<>();
        for (JsonElement element : patrol) {
            JsonArray pair = element.getAsJsonArray();
            double dx = pair.get(0).getAsDouble();
            double dz = pair.get(1).getAsDouble();
            points.add(origin.clone().add(dx, 0, dz));
        }
        return points;
    }

    private static void advancePatrol() {
        if (patrolPoints.isEmpty() || patrolId == null) {
            return;
        }
        patrolIndex = (patrolIndex + 1) % patrolPoints.size();
        Entity entity = Bukkit.getEntity(patrolId);
        if (entity == null) {
            return;
        }
        Location next = patrolPoints.get(patrolIndex);
        entity.teleport(next);
    }

    private static void track(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Location here = player.getLocation();
        if (lastTracked != null && here.getWorld().equals(lastTracked.getWorld())) {
            pathBlocks += here.distance(lastTracked);
        }
        lastTracked = here.clone();
        Location patrol = patrolLocation(here.getWorld());
        if (patrol != null && here.distance(patrol) <= NEAR_PATROL) {
            nearPatrolSamples++;
        }
    }

    private static void spawnHostiles(World world, Location origin, JsonObject spec) {
        String typeName = spec.has("type") ? spec.get("type").getAsString() : "zombie";
        EntityType type;
        try {
            type = EntityType.valueOf(typeName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            type = EntityType.ZOMBIE;
        }
        if (!type.isAlive()) {
            type = EntityType.ZOMBIE;
        }
        int count = spec.has("count") ? spec.get("count").getAsInt() : 1;
        int dx = spec.has("dx") ? spec.get("dx").getAsInt() : 6;
        int dz = spec.has("dz") ? spec.get("dz").getAsInt() : 0;
        Location at = origin.clone().add(dx, 0, dz);
        at.setY(world.getHighestBlockYAt(at) + 1);
        for (int i = 0; i < count; i++) {
            Location spot = at.clone().add(i * 1.5, 0, 0);
            Entity entity = world.spawnEntity(spot, type);
            if (entity instanceof LivingEntity living) {
                living.getPersistentDataContainer().set(harnessMobKey(), PersistentDataType.BYTE, (byte) 1);
                if (living instanceof Monster monster) {
                    monster.setTarget(null);
                }
            }
            hostilesSpawned++;
        }
    }
}