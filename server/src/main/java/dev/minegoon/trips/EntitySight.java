package dev.minegoon.trips;

import dev.minegoon.MainThread;
import dev.minegoon.spawn.Helper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Finds and describes entities near the helper for follow and perception tools. */
public final class EntitySight {

    private static final int DEFAULT_RADIUS = 32;
    private static final int MAX_LISTED = 24;

    private final MainThread main;
    private final Helper helper;

    public EntitySight(MainThread main, Helper helper) {
        this.main = main;
        this.helper = helper;
    }

    public record Sight(String kind, String name, String handle, double distance, int x, int y, int z) {
        public String line() {
            String label = name == null || name.isBlank() ? kind : kind + " \"" + name + "\"";
            return label + " " + handle + " ~" + Math.round(distance) + " blocks at " + x + " " + y + " " + z;
        }
    }

    /** Entities within {@code radius} blocks, nearest first. */
    public List<Sight> nearby(double radius) {
        if (!main.call(helper::online)) {
            return List.of();
        }
        return main.call(() -> {
            Player player = helper.player();
            List<Sight> seen = new ArrayList<>();
            for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
                if (entity.equals(player)) {
                    continue;
                }
                seen.add(describe(player, entity));
            }
            seen.sort(Comparator.comparingDouble(Sight::distance));
            return seen.size() <= MAX_LISTED ? seen : seen.subList(0, MAX_LISTED);
        });
    }

    public boolean isHostile(UUID id) {
        return main.call(() -> {
            Entity entity = Bukkit.getEntity(id);
            return entity instanceof Enemy;
        });
    }

    /** Resolves a UUID prefix, online player name, custom name, or entity type id. */
    public Optional<UUID> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String trimmed = token.trim();
        try {
            return Optional.of(UUID.fromString(trimmed));
        } catch (IllegalArgumentException ignored) {
        }
        if (trimmed.length() >= 8 && trimmed.length() <= 36) {
            Optional<UUID> prefix = byPrefix(trimmed);
            if (prefix.isPresent()) {
                return prefix;
            }
        }
        Player named = Bukkit.getPlayerExact(trimmed);
        if (named != null && main.call(helper::online) && named.getWorld().equals(helper.player().getWorld())) {
            return Optional.of(named.getUniqueId());
        }
        return matchNearby(trimmed);
    }

    private Optional<UUID> matchNearby(String token) {
        if (!main.call(helper::online)) {
            return Optional.empty();
        }
        String lower = token.toLowerCase(Locale.ROOT);
        return main.call(() -> {
            Player player = helper.player();
            Entity best = null;
            double bestDistance = Double.MAX_VALUE;
            for (Entity entity : player.getNearbyEntities(DEFAULT_RADIUS, DEFAULT_RADIUS, DEFAULT_RADIUS)) {
                String type = entity.getType().getKey().value().toLowerCase(Locale.ROOT);
                String custom = entity.getCustomName();
                boolean matches = lower.equals(type) || type.contains(lower)
                    || (custom != null && custom.equalsIgnoreCase(token))
                    || (custom != null && custom.toLowerCase(Locale.ROOT).contains(lower));
                if (!matches) {
                    continue;
                }
                if (!dev.minegoon.world.WorldLocations.sameWorld(player.getLocation(), entity.getLocation())) {
                    continue;
                }
                double distance = entity.getLocation().distanceSquared(player.getLocation());
                if (distance < bestDistance) {
                    best = entity;
                    bestDistance = distance;
                }
            }
            return best == null ? Optional.empty() : Optional.of(best.getUniqueId());
        });
    }

    private Optional<UUID> byPrefix(String prefix) {
        if (!main.call(helper::online)) {
            return Optional.empty();
        }
        String lower = prefix.toLowerCase(Locale.ROOT);
        return main.call(() -> {
            Player player = helper.player();
            for (Entity entity : player.getNearbyEntities(DEFAULT_RADIUS, DEFAULT_RADIUS, DEFAULT_RADIUS)) {
                String id = entity.getUniqueId().toString().toLowerCase(Locale.ROOT);
                if (id.startsWith(lower)) {
                    return Optional.of(entity.getUniqueId());
                }
            }
            return Optional.empty();
        });
    }

    private static Sight describe(Player viewer, Entity entity) {
        Vector delta = entity.getLocation().toVector().subtract(viewer.getLocation().toVector());
        String kind = entity.getType().getKey().value();
        String name = entity.getCustomName();
        String handle = entity.getUniqueId().toString().substring(0, 8);
        return new Sight(kind, name, handle, delta.length(), entity.getLocation().getBlockX(),
            entity.getLocation().getBlockY(), entity.getLocation().getBlockZ());
    }
}