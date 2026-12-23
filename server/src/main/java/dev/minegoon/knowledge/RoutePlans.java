package dev.minegoon.knowledge;

import dev.minegoon.ItemSet;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Material;
import org.yaml.snakeyaml.Yaml;

/**
 * Short lab tasks and player routes. Each route has a machine-readable
 * {@link WorldState} so the harness can reset the helper the same way every time.
 * Recipe planning is unchanged; these are guides and test fixtures. See
 * docs/07-route-plans.md and scripts/route_plans.py.
 */
public final class RoutePlans {

    /**
     * One stack in a slot. {@code slot} uses hotbar.0–8, inventory.9–35, armor.head,
     * armor.chest, armor.legs, armor.feet, off_hand. {@code durability_pct} is 1–100
     * remaining; {@code damage} is the Minecraft damage tag if set instead.
     */
    public record ItemStack(String id, int count, String slot, Integer durabilityPct, Integer damage) {
    }

    public record Effect(String id, int amplifier, int seconds) {
    }

    /**
     * Exact helper state before a step or route. Position {@code at} is spawn,
     * spread x/z, or fixed coords. {@code world} is usually the lane world name
     * or overworld for templates.
     */
    public record WorldState(
            String world,
            String dimension,
            String at,
            Integer spreadX,
            Integer spreadZ,
            Double x,
            Double y,
            Double z,
            Float yaw,
            Float pitch,
            String biome,
            String time,
            Boolean clearWeather,
            Double health,
            Integer food,
            Float saturation,
            List<Effect> effects,
            List<ItemStack> items) {

        public boolean hasPosition() {
            return at != null && !at.isBlank();
        }
    }

    public record Step(
            String title,
            String done,
            WorldState state,
            String where,
            String fallback,
            String pitfalls,
            int estimateSeconds,
            int timeoutSeconds) {
    }

    public record Route(
            String id,
            Material item,
            int count,
            WorldState state,
            int estimateSeconds,
            int timeoutSeconds,
            String summary,
            List<Step> steps) {

        boolean matches(Material goal, int amount) {
            return item != null && item == goal && amount == count;
        }

        boolean matches(ItemSet goals, int amount) {
            return item != null && goals.contains(item) && amount == count;
        }

        /** State before the route: route block, else first step. */
        public WorldState initialState() {
            if (state != null && state.hasPosition()) {
                return state;
            }
            if (!steps.isEmpty() && steps.getFirst().state() != null) {
                return steps.getFirst().state();
            }
            return state;
        }

        public String logLine() {
            return summary + " (estimate " + estimateSeconds + "s, cap " + timeoutSeconds + "s, route " + id + ").";
        }

        public String previewSuffix() {
            StringBuilder text = new StringBuilder(" Route ").append(id).append(": ").append(summary);
            for (int i = 0; i < steps.size(); i++) {
                Step step = steps.get(i);
                text.append(' ').append(i + 1).append(") ").append(step.title());
            }
            return text.append('.').toString();
        }
    }

    private final List<Route> routes;

    private RoutePlans(List<Route> routes) {
        this.routes = List.copyOf(routes);
    }

    public static RoutePlans read(Reader yaml) {
        Map<String, Object> root = map(new Yaml().load(yaml));
        List<Route> routes = new ArrayList<>();
        map(root.get("routes")).forEach((id, entry) -> routes.add(route(id, map(entry))));
        return new RoutePlans(routes);
    }

    public List<Route> all() {
        return routes;
    }

    public Optional<Route> forGoal(Material item, int count) {
        if (item == null) {
            return Optional.empty();
        }
        return routes.stream().filter(route -> route.matches(item, count)).findFirst();
    }

    public Optional<Route> forGoal(ItemSet items, int count) {
        return routes.stream().filter(route -> route.matches(items, count)).findFirst();
    }

    public Optional<Route> byId(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        return routes.stream().filter(route -> route.id().equals(key)).findFirst();
    }

    private static Route route(String id, Map<String, Object> fields) {
        Map<String, Object> goal = map(fields.get("goal"));
        Material item = null;
        int count = 0;
        if (goal.containsKey("item")) {
            item = Material.matchMaterial(String.valueOf(goal.get("item")));
            if (item == null) {
                throw new IllegalArgumentException("route " + id + ": unknown item " + goal.get("item"));
            }
            count = goal.containsKey("count") ? number(goal.get("count")) : 1;
        }
        String summary = text(fields.get("summary"));
        WorldState routeState = state(map(fields.get("state")));
        List<Step> steps = new ArrayList<>();
        Object stepList = fields.get("steps");
        if (stepList instanceof List<?> list) {
            for (Object raw : list) {
                Map<String, Object> step = map(raw);
                int[] stepTiming = timing(step);
                steps.add(new Step(
                        text(step.get("title")),
                        text(step.get("done")),
                        state(map(step.get("state"))),
                        text(step.get("where")),
                        text(step.get("fallback")),
                        text(step.get("pitfalls")),
                        stepTiming[0],
                        stepTiming[1]));
            }
        }
        int[] routeTiming = timing(fields);
        if (!steps.isEmpty() && !fields.containsKey("estimate_seconds")) {
            int estimate = steps.stream().mapToInt(Step::estimateSeconds).sum();
            int timeout = steps.stream().mapToInt(Step::timeoutSeconds).sum();
            routeTiming = new int[] {estimate, timeout};
        }
        return new Route(
                id.toLowerCase(Locale.ROOT),
                item,
                count,
                routeState,
                routeTiming[0],
                routeTiming[1],
                summary,
                List.copyOf(steps));
    }

    /** {@code estimate_seconds} and {@code timeout_seconds}; timeout defaults to 35% over estimate. */
    private static int[] timing(Map<String, Object> fields) {
        int estimate = seconds(fields, "estimate_seconds", "time_minutes");
        int timeout = fields.containsKey("timeout_seconds")
                ? number(fields.get("timeout_seconds"))
                : (int) Math.ceil(estimate * 1.35);
        if (timeout < estimate) {
            throw new IllegalArgumentException("timeout_seconds below estimate_seconds");
        }
        return new int[] {estimate, timeout};
    }

    private static int seconds(Map<String, Object> fields, String secondsKey, String minutesFallback) {
        if (fields.containsKey(secondsKey)) {
            return number(fields.get(secondsKey));
        }
        if (fields.containsKey(minutesFallback)) {
            return number(fields.get(minutesFallback)) * 60;
        }
        return 180;
    }

    private static WorldState state(Map<String, Object> fields) {
        if (fields.isEmpty()) {
            return null;
        }
        Map<String, Object> pos = map(fields.get("position"));
        String at = text(pos.get("at"));
        if (at.isEmpty()) {
            at = text(pos.get("type"));
        }
        Integer spreadX = null;
        Integer spreadZ = null;
        Double x = null;
        Double y = null;
        Double z = null;
        if ("spread".equalsIgnoreCase(at)) {
            spreadX = pos.containsKey("x") ? number(pos.get("x")) : 0;
            spreadZ = pos.containsKey("z") ? number(pos.get("z")) : 0;
        } else if ("coords".equalsIgnoreCase(at) && pos.containsKey("y")) {
            x = doubleOf(pos.get("x"));
            y = doubleOf(pos.get("y"));
            z = doubleOf(pos.get("z"));
        }
        return new WorldState(
                text(fields.get("world")),
                text(fields.get("dimension")),
                at.isEmpty() ? "spawn" : at,
                spreadX,
                spreadZ,
                x,
                y,
                z,
                pos.containsKey("yaw") ? floatOf(pos.get("yaw")) : null,
                pos.containsKey("pitch") ? floatOf(pos.get("pitch")) : null,
                text(fields.get("biome")),
                text(fields.get("time")),
                bool(fields.get("clear_weather")),
                fields.containsKey("health") ? doubleOf(fields.get("health")) : null,
                fields.containsKey("food") ? number(fields.get("food")) : null,
                fields.containsKey("saturation") ? floatOf(fields.get("saturation")) : null,
                effects(fields.get("effects")),
                itemStacks(fields.get("items")));
    }

    private static List<ItemStack> itemStacks(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (Object raw : list) {
            Map<String, Object> stack = map(raw);
            stacks.add(new ItemStack(
                    text(stack.get("id")),
                    stack.containsKey("count") ? number(stack.get("count")) : 1,
                    text(stack.get("slot")),
                    stack.containsKey("durability_pct") ? number(stack.get("durability_pct")) : null,
                    stack.containsKey("damage") ? number(stack.get("damage")) : null));
        }
        return List.copyOf(stacks);
    }

    private static List<Effect> effects(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Effect> parsed = new ArrayList<>();
        for (Object raw : list) {
            Map<String, Object> effect = map(raw);
            parsed.add(new Effect(
                    text(effect.get("id")),
                    effect.containsKey("amplifier") ? number(effect.get("amplifier")) : 0,
                    effect.containsKey("seconds") ? number(effect.get("seconds")) : 30));
        }
        return List.copyOf(parsed);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        ((Map<Object, Object>) raw).forEach((key, entry) -> copy.put(String.valueOf(key), entry));
        return copy;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static int number(Object value) {
        if (value == null) {
            return 0;
        }
        return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
    }

    private static double doubleOf(Object value) {
        return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
    }

    private static float floatOf(Object value) {
        return value instanceof Number number ? number.floatValue() : Float.parseFloat(String.valueOf(value));
    }

    private static Boolean bool(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }
}