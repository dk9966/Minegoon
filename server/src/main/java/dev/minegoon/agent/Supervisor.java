package dev.minegoon.agent;

import dev.minegoon.jobs.JobBoard;
import dev.minegoon.jobs.Task;
import dev.minegoon.memory.Notebook;
import dev.minegoon.spawn.Helper;
import dev.minegoon.trips.Vitals;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;

/**
 * Watches the helper every tick while it is online. Reflexes still handle
 * immediate survival; this layer raises advisories for the next model turn and
 * records patterns that belong in the failure index.
 */
public final class Supervisor {

    private static final double HOSTILE_RADIUS = 10;
    private static final int LAVA_NEAR = 3;
    private static final int FIRE_NEAR = 2;
    private static final int TICKS_BETWEEN_HEAVY = 10;

    private final Helper helper;
    private final Notebook notebook;
    private final JobBoard jobs;
    private final BooleanSupplier fighting;
    private final BooleanSupplier running;
    private final LongSupplier clock;
    private final ProgressWatch progress = new ProgressWatch();
    private final CopyOnWriteArrayList<String> advisories = new CopyOnWriteArrayList<>();
    private int tickCounter;

    public Supervisor(Helper helper, Notebook notebook, JobBoard jobs, BooleanSupplier fighting,
                      BooleanSupplier running, LongSupplier clock) {
        this.helper = helper;
        this.notebook = notebook;
        this.jobs = jobs;
        this.fighting = fighting;
        this.running = running;
        this.clock = clock;
    }

    /** Main thread. Runs after reflexes each tick. */
    public void tick() {
        Player player = helper.player();
        if (player == null || player.isDead()) {
            return;
        }
        long now = clock.getAsLong();
        Pos feet = Pos.of(player.getLocation());
        progress.sample(feet, now);
        boolean working = jobs.current().filter(task -> task.status() == Task.Status.ACTIVE).isPresent();
        if (!working) {
            progress.reset(now);
        }
        Vitals vitals = Vitals.of(player);
        if (vitals.starving() && !fighting.getAsBoolean() && !running.getAsBoolean()) {
            push("ADVISORY: Out of food and health cannot regenerate. Call recover before leaving.");
        } else if (vitals.lowHealth() && vitals.outOfFood()) {
            push("ADVISORY: Health is low and nothing edible is carried.");
        }
        if (progress.stoodStill(now) && working) {
            push("ADVISORY: No movement for two minutes while a task is active. Try another approach or ask for help.");
            notebook.recordFailure("progress", worldName(player), "stood_still",
                "change tactic or location");
        }
        if (progress.looping() && working) {
            push("ADVISORY: Walking in a loop. Pick a different destination or skill.");
            notebook.recordFailure("path", worldName(player), "loop",
                "go somewhere new or back to a remembered place");
            progress.reset(now);
        }
        if (tickCounter++ % TICKS_BETWEEN_HEAVY == 0) {
            scanHazards(player, vitals);
        }
    }

    private void scanHazards(Player player, Vitals vitals) {
        Location at = player.getLocation();
        World world = at.getWorld();
        if (world == null) {
            return;
        }
        if (player.getRemainingAir() < player.getMaximumAir() * 0.25 && player.isInWater()) {
            push("ADVISORY: Air is running out underwater.");
        }
        if (player.getFireTicks() > 0) {
            push("ADVISORY: On fire.");
        }
        int bx = at.getBlockX();
        int by = at.getBlockY();
        int bz = at.getBlockZ();
        boolean lavaNear = false;
        for (int dx = -LAVA_NEAR; dx <= LAVA_NEAR && !lavaNear; dx++) {
            for (int dy = -1; dy <= 2 && !lavaNear; dy++) {
                for (int dz = -LAVA_NEAR; dz <= LAVA_NEAR && !lavaNear; dz++) {
                    Material type = world.getBlockAt(bx + dx, by + dy, bz + dz).getType();
                    if (type == Material.LAVA) {
                        lavaNear = true;
                    }
                }
            }
        }
        if (lavaNear) {
            push("ADVISORY: Lava is very close.");
        }
        Block under = world.getBlockAt(bx, by - 1, bz);
        if (Blocks.harmful(under.getType())) {
            push("ADVISORY: Standing on " + under.getType().name().toLowerCase() + ".");
        }
        int hostiles = countHostiles(player);
        if (hostiles > 0 && !fighting.getAsBoolean() && !running.getAsBoolean() && vitals.lowHealth()) {
            push("ADVISORY: " + hostiles + " hostile mob(s) nearby while health is low.");
        }
        double fall = -player.getVelocity().getY();
        if (!player.isOnGround() && fall > 0.6 && at.getY() < world.getHighestBlockYAt(at) - 4) {
            push("ADVISORY: Falling fast.");
        }
    }

    private int countHostiles(Player player) {
        return (int) player.getNearbyEntities(HOSTILE_RADIUS, HOSTILE_RADIUS, HOSTILE_RADIUS).stream()
            .filter(entity -> entity instanceof Monster).count();
    }

    /** Advisories since the last drain; cleared after read. */
    public List<String> drainAdvisories() {
        List<String> copy = new ArrayList<>(advisories);
        advisories.clear();
        return copy;
    }

    private void push(String line) {
        if (!advisories.contains(line)) {
            advisories.add(line);
        }
    }

    public String advisoryBlock() {
        List<String> lines = drainAdvisories();
        if (lines.isEmpty()) {
            return "";
        }
        return "Supervisor:\n" + String.join("\n", lines.stream().map(s -> "  " + s).toList()) + "\n";
    }

    private static String worldName(Player player) {
        World world = player.getWorld();
        return world == null ? "unknown" : world.getName();
    }
}