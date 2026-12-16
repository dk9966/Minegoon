package dev.minegoon.harness;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Inspector;
import dev.minegoon.jobs.Job;
import dev.minegoon.jobs.JobBoard;
import dev.minegoon.jobs.Task;
import dev.minegoon.spawn.Helper;
import dev.minegoon.trips.Vitals;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;

/** Lab-only: writes one JSON snapshot of the helper and its surroundings for the harness. */
public final class SnapshotExporter {

    static final int RADIUS = 8;
    private static final int BELOW = 4;
    private static final int ABOVE = 6;

    private SnapshotExporter() {
    }

    public static void write(Helper helper, JobBoard board, Inspector inspector, Path file) {
        Player player = helper.player();
        if (player == null) {
            throw new IllegalStateException("helper is not in the world");
        }
        JsonObject root = new JsonObject();
        root.addProperty("at", System.currentTimeMillis());
        Location at = player.getLocation();
        JsonObject body = new JsonObject();
        body.addProperty("world", at.getWorld().getName());
        body.addProperty("x", at.getX());
        body.addProperty("y", at.getY());
        body.addProperty("z", at.getZ());
        body.addProperty("yaw", at.getYaw());
        Vitals vitals = Vitals.of(player);
        body.addProperty("health", vitals.health());
        body.addProperty("food", vitals.food());
        root.add("helper", body);
        root.add("work", work(board, inspector));
        root.add("columns", columns(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        root.add("mobs", mobs(player));
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().create().toJson(root));
            Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static JsonObject work(JobBoard board, Inspector inspector) {
        JsonObject work = new JsonObject();
        Task task = board.current().orElse(null);
        if (task == null) {
            work.addProperty("task", "");
            return work;
        }
        work.addProperty("task", task.describe());
        work.addProperty("status", task.status().name());
        work.addProperty("reason", task.reason() == null ? "" : task.reason());
        work.addProperty("deaths", task.deaths());
        work.addProperty("have", inspector.have(task.goalItems()));
        work.addProperty("need", task.count());
        board.next(task.id()).ifPresentOrElse(job -> {
            work.addProperty("step", job.step().describe());
            work.addProperty("attempts", job.attempts());
            work.addProperty("last_error", job.lastError() == null ? "" : job.lastError());
        }, () -> work.addProperty("step", "finishing"));
        return work;
    }

    private static JsonArray columns(World world, int bx, int by, int bz) {
        JsonArray rows = new JsonArray();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                int x = bx + dx;
                int z = bz + dz;
                Column top = topColumn(world, x, by, z);
                JsonArray row = new JsonArray();
                row.add(dx);
                row.add(dz);
                row.add(top.y - by);
                row.add(ItemSet.key(top.material));
                rows.add(row);
            }
        }
        return rows;
    }

    private record Column(int y, Material material) {
    }

    private static Column topColumn(World world, int x, int by, int z) {
        int low = Math.max(world.getMinHeight(), by - BELOW);
        int high = Math.min(world.getMaxHeight() - 1, by + ABOVE);
        for (int y = high; y >= low; y--) {
            Material type = world.getBlockAt(x, y, z).getType();
            if (!type.isAir()) {
                return new Column(y, type);
            }
        }
        return new Column(by, Material.AIR);
    }

    private static JsonArray mobs(Player player) {
        JsonArray rows = new JsonArray();
        for (Entity entity : player.getNearbyEntities(RADIUS, RADIUS, RADIUS)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (entity instanceof Player) {
                continue;
            }
            JsonArray row = new JsonArray();
            row.add(entity.getType().name().toLowerCase());
            row.add(Math.round(entity.getX() - player.getX()));
            row.add(Math.round(entity.getZ() - player.getZ()));
            row.add(living instanceof Monster);
            rows.add(row);
        }
        return rows;
    }
}