package dev.minegoon.lab;

import com.google.gson.Gson;
import dev.minegoon.MainThread;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Pos;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

/**
 * Keeps the ground where something went wrong, so the same moment can be tried
 * again in a minute instead of hoping a long trip meets it again. A snap is the
 * blocks in a {@link #SIZE}-block cube around the helper, saved as a structure
 * file, with where the body stood and what it carried. Every lane copies one
 * world, so a course goes back at the same coordinates, with the real land
 * around it: only the cube shows what the trip had done to it.
 */
public final class Courses {

    public static final int SIZE = 48;
    private static final int GAP_TICKS = 60 * 20;

    /** What a snap knew about the body and the trouble. */
    public record Item(String item, int n, int damage) {
    }

    public record Meta(String id, String why, Map<String, Object> about, String world, long seed, int[] corner,
                       int size, double[] feet, double health, int food, List<Item> items, int tick, long ms,
                       String trace) {
    }

    private final MainThread main;
    private final Helper helper;
    private final Trace trace;
    private final Path snaps;
    private final Path library;
    private final Logger log;
    private final Gson gson = new Gson();
    private int lastSnap = -GAP_TICKS;

    /** {@code snaps} is where this lane's snaps go; {@code library} holds the courses kept from them. */
    public Courses(MainThread main, Helper helper, Trace trace, Path snaps, Path library, Logger log) {
        this.main = main;
        this.helper = helper;
        this.trace = trace;
        this.snaps = snaps;
        this.library = library;
        this.log = log;
        trace.watch(this::snap);
    }

    /**
     * Snaps the ground around the helper, at most once a minute, while a trip is
     * recorded. Any thread; on the main thread at once, so a death is kept
     * before the helper respawns.
     */
    public void snap(String why, Map<String, Object> about) {
        if (!trace.on()) {
            return;
        }
        Runnable take = () -> {
            int now = Bukkit.getCurrentTick();
            if (now - lastSnap < GAP_TICKS || !helper.online()) {
                return;
            }
            lastSnap = now;
            String id = trace.id() + "-" + now;
            try {
                save(id, why, about);
                trace.event("snap", "id", id, "why", why);
            } catch (IOException e) {
                log.warning("Could not keep the ground for " + why + ": " + e.getMessage());
            }
        };
        if (Bukkit.isPrimaryThread()) {
            take.run();
        } else {
            main.run(take);
        }
    }

    /** Forgets this lane's snaps, for a new trip. */
    public void clear() throws IOException {
        if (!Files.isDirectory(snaps)) {
            return;
        }
        try (var files = Files.list(snaps)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }
    }

    private void save(String id, String why, Map<String, Object> about) throws IOException {
        Player player = helper.player();
        Location at = player.getLocation();
        World world = at.getWorld();
        Pos feet = Pos.standing(at);
        int half = SIZE / 2;
        int bottom = Math.max(world.getMinHeight(), Math.min(feet.y() - half, world.getMaxHeight() - SIZE));
        Location corner = new Location(world, feet.x() - half, bottom, feet.z() - half);
        Structure ground = Bukkit.getStructureManager().createStructure();
        ground.fill(corner, new BlockVector(SIZE, SIZE, SIZE), false);
        Files.createDirectories(snaps);
        Bukkit.getStructureManager().saveStructure(snaps.resolve(id + ".nbt").toFile(), ground);
        Meta meta = new Meta(id, why, about, world.getName(), world.getSeed(),
            new int[] {corner.getBlockX(), corner.getBlockY(), corner.getBlockZ()}, SIZE,
            new double[] {at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch()},
            player.getHealth(), player.getFoodLevel(), items(player), Bukkit.getCurrentTick(),
            System.currentTimeMillis(), trace.id());
        Files.writeString(snaps.resolve(id + ".json"), gson.toJson(meta), StandardCharsets.UTF_8);
    }

    private static List<Item> items(Player player) {
        List<Item> items = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && !stack.getType().isAir()) {
                int damage = stack.getItemMeta() instanceof Damageable worn ? worn.getDamage() : 0;
                items.add(new Item(stack.getType().getKey().value(), stack.getAmount(), damage));
            }
        }
        return items;
    }

    /**
     * Puts a kept course back in this world and the helper in it: the same
     * blocks, the same spot, the same pack, health, and hunger. Main thread.
     * Returns what happened, for the console.
     */
    public String place(String id) throws IOException {
        Path json = library.resolve(id + ".json");
        Path nbt = library.resolve(id + ".nbt");
        if (!Files.exists(json) || !Files.exists(nbt)) {
            return "No course named " + id + " in " + library + ".";
        }
        Meta meta = gson.fromJson(Files.readString(json, StandardCharsets.UTF_8), Meta.class);
        World world = helper.player().getWorld();
        if (world.getSeed() != meta.seed()) {
            return "Course " + id + " was kept on another world (seed " + meta.seed() + ").";
        }
        Structure ground = Bukkit.getStructureManager().loadStructure(nbt.toFile());
        Location corner = new Location(world, meta.corner()[0], meta.corner()[1], meta.corner()[2]);
        ground.place(corner, false, StructureRotation.NONE, Mirror.NONE, 0, 1, new Random());
        helper.reset();
        helper.clearMobs();
        Player player = helper.player();
        double[] feet = meta.feet();
        player.teleport(new Location(world, feet[0], feet[1], feet[2], (float) feet[3], (float) feet[4]));
        for (Item item : meta.items()) {
            Material type = Material.matchMaterial(item.item());
            if (type == null) {
                continue;
            }
            ItemStack stack = new ItemStack(type, item.n());
            if (item.damage() > 0 && stack.getItemMeta() instanceof Damageable worn) {
                worn.setDamage(item.damage());
                stack.setItemMeta(worn);
            }
            player.getInventory().addItem(stack);
        }
        double most = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        player.setHealth(Math.max(1, Math.min(most, meta.health())));
        player.setFoodLevel(meta.food());
        return "Placed course " + id + " at " + Pos.of(corner) + ".";
    }
}
