package dev.minegoon.knowledge;

import dev.minegoon.trips.Bestiary;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.yaml.snakeyaml.Yaml;

/**
 * Bundled survival modules chosen per mission turn without an extra model call.
 */
public final class Playbook {

    static final int DEFAULT_BUDGET_CHARS = 1_200;
    static final int MAX_MODULES = 2;
    static final double COMBAT_HEALTH = 10.0;
    static final double HOSTILE_RADIUS = 10.0;

    private final Map<String, Module> modules;

    public Playbook(Map<String, Module> modules) {
        this.modules = Map.copyOf(modules);
    }

    public static Playbook read(InputStream stream) {
        Yaml yaml = new Yaml();
        @SuppressWarnings("unchecked")
        Map<String, Object> root;
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            root = yaml.load(reader);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not read playbook.yml", e);
        }
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> raw = (Map<String, Map<String, Object>>) root.get("modules");
        if (raw == null || raw.isEmpty()) {
            throw new IllegalStateException("playbook.yml: missing modules");
        }
        Map<String, Module> built = new HashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : raw.entrySet()) {
            String id = entry.getKey();
            Map<String, Object> spec = entry.getValue();
            String text = Objects.toString(spec.get("text"), "").strip();
            boolean always = Boolean.TRUE.equals(spec.get("always_candidate"));
            List<String> matchRequest = strings(spec.get("match_request"));
            List<String> matchTools = strings(spec.get("match_tools"));
            built.put(id, new Module(id, text, always, matchRequest, matchTools));
        }
        return new Playbook(built);
    }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(o -> o.toString().toLowerCase(Locale.ROOT)).toList();
        }
        return List.of();
    }

    public Set<String> moduleIds() {
        return modules.keySet();
    }

    public Module module(String id) {
        return modules.get(id);
    }

    public String select(String request, String upcomingTool, BodySnapshot body) {
        return select(request, upcomingTool, body, DEFAULT_BUDGET_CHARS);
    }

    public String select(String request, String upcomingTool, BodySnapshot body, int budgetChars) {
        if (modules.isEmpty() || budgetChars <= 0) {
            return "";
        }
        String requestLower = request == null ? "" : request.toLowerCase(Locale.ROOT);
        String tool = upcomingTool == null ? "" : upcomingTool.trim();
        boolean forceCombat = body.health() <= COMBAT_HEALTH || body.hostileWithin10();

        List<Scored> scored = new ArrayList<>();
        for (Module module : modules.values()) {
            int score = score(module, requestLower, tool, body);
            if (score > 0) {
                scored.add(new Scored(module, score));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed().thenComparing(s -> s.module().id()));

        List<Module> picked = new ArrayList<>();
        Module combat = modules.get("combat_survive");

        if (forceCombat && combat != null) {
            Module primary = topExcluding(scored, "combat_survive");
            if (primary != null) {
                picked.add(primary);
            }
            picked.add(combat);
        } else {
            for (Scored s : scored) {
                if (picked.size() >= MAX_MODULES) {
                    break;
                }
                if (!picked.contains(s.module())) {
                    picked.add(s.module());
                }
            }
        }

        if (picked.isEmpty()) {
            Module core = modules.get("core_rules");
            if (core != null && core.alwaysCandidate()) {
                picked.add(core);
            }
        }

        return formatModules(picked, budgetChars);
    }

    private static Module topExcluding(List<Scored> scored, String excludeId) {
        for (Scored s : scored) {
            if (!s.module().id().equals(excludeId)) {
                return s.module();
            }
        }
        return null;
    }

    int score(Module module, String requestLower, String tool, BodySnapshot body) {
        int score = 0;
        if (module.alwaysCandidate()) {
            score += 1;
        }
        for (String keyword : module.matchRequest()) {
            if (!keyword.isEmpty() && requestLower.contains(keyword)) {
                score += 3;
                break;
            }
        }
        for (String matchTool : module.matchTools()) {
            if (!matchTool.isEmpty() && tool.equals(matchTool)) {
                score += 2;
                break;
            }
        }
        score += stateBonus(module.id(), body);
        return score;
    }

    int stateBonus(String id, BodySnapshot body) {
        return switch (id) {
            case "early_gear" -> body.belowIronToolTier() ? 2 : 0;
            case "coal_surface" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD && body.feetY() >= 48 ? 2 : 0;
            case "iron_caves" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD
                && body.feetY() <= 56 && body.feetY() >= 8 && body.belowIronToolTier() ? 2 : 0;
            case "diamond_deep" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD && body.feetY() <= -40 ? 2 : 0;
            case "cave_travel" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD && body.feetY() < 50 ? 2 : 0;
            case "combat_survive" -> body.health() <= COMBAT_HEALTH || body.hostileWithin10() ? 2 : 0;
            case "nether_fortress" -> body.dimension() == BodySnapshot.Dimension.NETHER ? 2 : 0;
            case "stronghold_eyes" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD
                && (body.feetY() < 60 || body.hasEnderEye()) ? 2 : 0;
            case "coop_companion" -> body.ownerNearby() ? 2 : 0;
            case "building" -> 0;
            case "farming" -> body.dimension() == BodySnapshot.Dimension.OVERWORLD && body.feetY() >= 60 && !body.night() ? 1 : 0;
            case "core_rules" -> 0;
            default -> 0;
        };
    }

    private String formatModules(List<Module> picked, int budget) {
        StringBuilder out = new StringBuilder("Playbook:\n");
        int headerLen = out.length();
        for (Module module : picked) {
            String block = "[" + module.id() + "]\n" + module.text().trim() + "\n";
            if (out.length() - headerLen + block.length() > budget) {
                if (out.length() > headerLen) {
                    break;
                }
                int allowed = budget - (out.length() - headerLen);
                if (allowed > 40) {
                    out.append(block, 0, Math.min(block.length(), allowed));
                    out.append('\n');
                }
                break;
            }
            out.append(block);
        }
        return out.toString().strip();
    }

    public static BodySnapshot snapshot(
        Player player,
        boolean night,
        String ownerName,
        double ownerProximityBlocks
    ) {
        World world = player.getWorld();
        BodySnapshot.Dimension dimension = switch (world.getEnvironment()) {
            case NETHER -> BodySnapshot.Dimension.NETHER;
            case THE_END -> BodySnapshot.Dimension.END;
            default -> BodySnapshot.Dimension.OVERWORLD;
        };
        boolean hostile = hostileWithin(player, HOSTILE_RADIUS);
        boolean ownerNearby = false;
        if (ownerName != null && !ownerName.isBlank()) {
            Player owner = player.getServer().getPlayerExact(ownerName);
            if (owner != null && owner.isOnline() && owner.getWorld().equals(world)) {
                ownerNearby = owner.getLocation().distanceSquared(player.getLocation())
                    <= ownerProximityBlocks * ownerProximityBlocks;
            }
        }
        PlayerInventory inv = player.getInventory();
        boolean enderEye = inv.contains(Material.ENDER_EYE);
        return new BodySnapshot(
            dimension,
            player.getLocation().getBlockY(),
            player.getHealth(),
            night,
            hostile,
            ownerNearby,
            belowIronToolTier(inv),
            enderEye
        );
    }

    private static boolean belowIronToolTier(PlayerInventory inv) {
        for (Material pick : List.of(
            Material.IRON_PICKAXE,
            Material.DIAMOND_PICKAXE,
            Material.NETHERITE_PICKAXE
        )) {
            if (inv.contains(pick)) {
                return false;
            }
        }
        return true;
    }

    static boolean hostileWithin(Player player, double radius) {
        for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (Bestiary.hostileTo(player, entity)) {
                return true;
            }
        }
        return false;
    }

    public record Module(
        String id,
        String text,
        boolean alwaysCandidate,
        List<String> matchRequest,
        List<String> matchTools
    ) {
    }

    public record BodySnapshot(
        Dimension dimension,
        int feetY,
        double health,
        boolean night,
        boolean hostileWithin10,
        boolean ownerNearby,
        boolean belowIronToolTier,
        boolean hasEnderEye
    ) {
        public enum Dimension {
            OVERWORLD,
            NETHER,
            END
        }

        public static BodySnapshot forTest(
            Dimension dimension,
            int feetY,
            double health,
            boolean night,
            boolean hostile,
            boolean ownerNearby,
            boolean belowIron,
            boolean enderEye
        ) {
            return new BodySnapshot(dimension, feetY, health, night, hostile, ownerNearby, belowIron, enderEye);
        }
    }

    private record Scored(Module module, int score) {
    }

    /** Classpath loader used in tests and plugin startup. */
    public static Playbook fromResource(ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream("playbook.yml")) {
            if (in == null) {
                throw new IllegalStateException("playbook.yml not on classpath");
            }
            return read(in);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load playbook.yml", e);
        }
    }
}