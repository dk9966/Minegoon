package dev.minegoon.lab;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * Writes what the helper's body does into the trace: where it is and how it
 * moves every tick, with the keys it held; once a second its health, its
 * inventory and the creatures around it; and the blocks around it every few
 * seconds and whenever something goes wrong. Each is written only when it
 * changed, and a pose at least once a second, so a reader carries the last one
 * forward. The world starts from a known copy, so those blocks and the breaks
 * and places are all a reader needs to see the ground. Main thread.
 */
public final class Recorder implements Listener {

    private static final int SECOND = 20;
    private static final int AREA_EVERY = 5 * SECOND;
    /** At most one extra look at the blocks this often, so a burning body does not ask every tick. */
    private static final int AREA_GAP = SECOND;
    private static final int AREA_RADIUS = 7;
    private static final int AREA_BELOW = 2;
    private static final int AREA_ABOVE = 2;
    private static final double CREATURE_RADIUS = 32;
    /** One character per block in an area layer, indexing its palette. */
    private static final String SYMBOLS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private final Helper helper;
    private final Trace trace;
    private volatile String areaWhy;
    private int areaAt = -AREA_GAP;
    private String lastPose = "";
    private int poseAt = -SECOND;
    private String lastArea = "";
    private String lastCreatures = "";
    private Map<String, Integer> held = Map.of();
    private double health = -1;
    private int food = -1;

    public Recorder(Helper helper, Trace trace) {
        this.helper = helper;
        this.trace = trace;
        trace.watch((why, about) -> areaWhy = why);
    }

    public void tick() {
        if (!trace.on() || !helper.online() || helper.player().isDead()) {
            return;
        }
        Player player = helper.player();
        pose(player);
        int tick = Bukkit.getCurrentTick();
        if (tick % SECOND == 0) {
            vitals(player);
            inventory(player);
            creatures(player);
        }
        String why = areaWhy;
        if (why != null && tick - areaAt >= AREA_GAP) {
            areaWhy = null;
            area(player.getLocation(), why);
        } else if (tick % AREA_EVERY == 0) {
            area(player.getLocation(), "every");
        }
    }

    private void pose(Player player) {
        Location at = player.getLocation();
        Vector velocity = player.getVelocity();
        double[] p = {round(at.getX(), 1000), round(at.getY(), 1000), round(at.getZ(), 1000)};
        double[] r = {round(at.getYaw(), 10), round(at.getPitch(), 10)};
        double[] v = {round(velocity.getX(), 1000), round(velocity.getY(), 1000), round(velocity.getZ(), 1000)};
        String f = flags(player);
        FakePlayer.Controls keys = helper.driven();
        Object[] in = keys == null ? null : new Object[] {round(keys.forward(), 100), round(keys.strafe(), 100),
            keys(keys)};
        String now = Arrays.toString(p) + Arrays.toString(r) + Arrays.toString(v) + f + Arrays.toString(in);
        int tick = Bukkit.getCurrentTick();
        if (now.equals(lastPose) && tick - poseAt < SECOND) {
            return;
        }
        lastPose = now;
        poseAt = tick;
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("k", "pose");
        line.put("p", p);
        line.put("r", r);
        line.put("v", v);
        line.put("f", f);
        if (in != null) {
            line.put("in", in);
        }
        trace.pose(line);
    }

    /** g on the ground, w in water, u head under water, l in lava, c on a ladder or vine, b walked into a wall. */
    private static String flags(Player player) {
        StringBuilder flags = new StringBuilder();
        if (FakePlayer.grounded(player)) {
            flags.append('g');
        }
        if (player.isInWater()) {
            flags.append('w');
        }
        if (player.isUnderWater()) {
            flags.append('u');
        }
        if (player.isInLava()) {
            flags.append('l');
        }
        if (FakePlayer.climbing(player)) {
            flags.append('c');
        }
        if (FakePlayer.bumped(player)) {
            flags.append('b');
        }
        return flags.toString();
    }

    /** j jump, s sprint, n sneak. */
    private static String keys(FakePlayer.Controls keys) {
        return (keys.jump() ? "j" : "") + (keys.sprint() ? "s" : "") + (keys.sneak() ? "n" : "");
    }

    private void vitals(Player player) {
        if (player.getHealth() != health || player.getFoodLevel() != food) {
            health = player.getHealth();
            food = player.getFoodLevel();
            trace.event("vitals", "hp", round(health, 10), "food", food);
        }
    }

    private void inventory(Player player) {
        Map<String, Integer> now = new TreeMap<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                now.merge(stack.getType().getKey().value(), stack.getAmount(), Integer::sum);
            }
        }
        if (!now.equals(held)) {
            held = now;
            trace.event("inv", "items", now);
        }
    }

    private void creatures(Player player) {
        List<Object[]> seen = new ArrayList<>();
        for (LivingEntity creature : player.getLocation().getNearbyLivingEntities(CREATURE_RADIUS)) {
            if (helper.is(creature)) {
                continue;
            }
            Location at = creature.getLocation();
            seen.add(new Object[] {creature.getType().getKey().value(), creature.getEntityId(),
                round(at.getX(), 10), round(at.getY(), 10), round(at.getZ(), 10)});
        }
        String now = seen.stream().map(Arrays::toString).toList().toString();
        if (!now.equals(lastCreatures)) {
            lastCreatures = now;
            trace.event("near", "mobs", seen);
        }
    }

    /**
     * The blocks around the feet, as layers from below to above. Each layer is a
     * string of one character per block, x fastest then z, indexing the palette.
     */
    private void area(Location at, String why) {
        areaAt = Bukkit.getCurrentTick();
        World world = at.getWorld();
        Pos feet = Pos.standing(at);
        Pos origin = feet.offset(-AREA_RADIUS, -AREA_BELOW, -AREA_RADIUS);
        int width = 2 * AREA_RADIUS + 1;
        int height = AREA_BELOW + AREA_ABOVE + 1;
        List<String> palette = new ArrayList<>();
        List<String> layers = new ArrayList<>();
        for (int dy = 0; dy < height; dy++) {
            StringBuilder layer = new StringBuilder(width * width);
            for (int dz = 0; dz < width; dz++) {
                for (int dx = 0; dx < width; dx++) {
                    Material type = world.getBlockAt(origin.x() + dx, origin.y() + dy, origin.z() + dz).getType();
                    String name = type.getKey().value();
                    int index = palette.indexOf(name);
                    if (index < 0) {
                        index = palette.size();
                        palette.add(name);
                    }
                    layer.append(index < SYMBOLS.length() ? SYMBOLS.charAt(index) : '?');
                }
            }
            layers.add(layer.toString());
        }
        String now = origin + palette.toString() + layers;
        if (why.equals("every") && now.equals(lastArea)) {
            return;
        }
        lastArea = now;
        trace.event("area", "why", why, "o", Trace.at(origin), "n", new int[] {width, height, width},
            "pal", palette, "cells", layers);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent event) {
        if (helper.is(event.getPlayer())) {
            trace.event(event.isCancelled() ? "guarded" : "break", "b", event.getBlock().getType().getKey().value(),
                "at", Trace.at(Pos.of(event.getBlock())));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (helper.is(event.getPlayer())) {
            trace.event("place", "b", event.getBlock().getType().getKey().value(),
                "at", Trace.at(Pos.of(event.getBlock())));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (helper.is(event.getEntity())) {
            ItemStack stack = event.getItem().getItemStack();
            trace.event("pickup", "item", stack.getType().getKey().value(), "n", stack.getAmount());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (!helper.is(event.getEntity()) || !(event.getEntity() instanceof Player player)) {
            return;
        }
        String by = event instanceof EntityDamageByEntityEvent hit ? attacker(hit.getDamager()) : null;
        trace.event("hurt", "cause", event.getCause().name().toLowerCase(), "by", by,
            "dmg", round(event.getFinalDamage(), 10), "hp", round(Math.max(0, player.getHealth()
                - event.getFinalDamage()), 10));
        areaWhy = "hurt";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!helper.is(event.getPlayer()) || !trace.on()) {
            return;
        }
        var cause = event.getPlayer().getLastDamageCause();
        String from = cause == null ? "unknown" : cause.getCause().name().toLowerCase();
        int[] at = Trace.at(Pos.of(event.getPlayer().getLocation()));
        trace.event("death", "cause", from, "at", at);
        area(event.getPlayer().getLocation(), "death");
        trace.trouble("died", "cause", from, "at", at);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent event) {
        if (helper.is(event.getPlayer())) {
            trace.event("eat", "item", event.getItem().getType().getKey().value());
        }
    }

    /** What the helper said in chat. Any thread. */
    public void said(String text) {
        trace.event("say", "text", text);
    }

    /** Who hit: for an arrow, who shot it. */
    private static String attacker(Entity damager) {
        if (damager instanceof Projectile shot && shot.getShooter() instanceof Entity shooter) {
            return shooter.getType().getKey().value();
        }
        return damager.getType().getKey().value();
    }

    private static double round(double value, double scale) {
        return Math.round(value * scale) / scale;
    }
}
