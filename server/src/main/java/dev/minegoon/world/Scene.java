package dev.minegoon.world;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bukkit.Material;

/**
 * The things a player would name in what the helper sees, grouped from single
 * blocks: a chest and its other half, the frame or sign that labels it, the
 * parts of one circuit, the plants of one field. Only the geometry is decided
 * here. What a thing is for, such as "the chest for diamonds", is the model's
 * to work out from what this says.
 */
public final class Scene {

    /** Redstone parts this close, in blocks along every axis, belong to one circuit. */
    private static final int CIRCUIT_GAP = 2;
    private static final int PARTS_SHOWN = 16;
    private static final int OTHERS_SHOWN = 20;
    private static final int PLACES_SHOWN = 4;

    public enum Kind {
        STORAGE, WORKSTATION, REDSTONE, CROP, BED, ENTRANCE, SIGN, OTHER
    }

    /**
     * A block that belongs to a thing. {@code state} is in words, such as
     * "on, facing north", or empty. {@code partner} is the other half of a
     * double chest, or null.
     */
    public record Part(Pos pos, Material type, String state, Pos partner) {

        public Part(Pos pos, Material type, String state) {
            this(pos, type, state, null);
        }

        String describe() {
            return name(type) + " at " + pos + (state.isEmpty() ? "" : " (" + state + ")");
        }
    }

    /** An item frame or a sign: the cell it is in, the block it hangs on, and what it shows, in words. */
    public record Label(Pos at, Pos on, String shows) {
    }

    /** A creature in sight: its kind such as "sheep", what is notable about it in words, and where it stands. */
    public record Creature(String kind, String details, Pos at) {
    }

    /** How many of a kind of block are in sight, and the nearest one. */
    public record Tally(int count, Pos nearest) {
    }

    private enum Relation {
        ON("on it"), ABOVE("above it"), BESIDE("beside it");

        private final String words;

        Relation(String words) {
            this.words = words;
        }
    }

    private final List<Part> parts;
    private final List<Label> labels;
    private final Map<Pos, String> names;
    private final Map<Material, Tally> others;
    private final List<Creature> creatures;

    /**
     * {@code names} are names given to containers in an anvil, by any cell of
     * the container. {@code creatures} come nearest first.
     */
    public Scene(List<Part> parts, List<Label> labels, Map<Pos, String> names, Map<Material, Tally> others,
                 List<Creature> creatures) {
        this.parts = parts;
        this.labels = labels;
        this.names = names;
        this.others = others;
        this.creatures = creatures;
    }

    public Scene(List<Part> parts, List<Label> labels, Map<Pos, String> names, Map<Material, Tally> others) {
        this(parts, labels, names, others, List.of());
    }

    public static Kind kind(Material type) {
        String name = type.name();
        return switch (type) {
            case CHEST, TRAPPED_CHEST, BARREL, ENDER_CHEST -> Kind.STORAGE;
            case CRAFTING_TABLE, FURNACE, SMOKER, BLAST_FURNACE, ANVIL, CHIPPED_ANVIL, DAMAGED_ANVIL,
                 ENCHANTING_TABLE, BREWING_STAND, SMITHING_TABLE, STONECUTTER, LOOM, CARTOGRAPHY_TABLE,
                 FLETCHING_TABLE, GRINDSTONE, COMPOSTER, LECTERN, CAULDRON, WATER_CAULDRON, LAVA_CAULDRON,
                 POWDER_SNOW_CAULDRON, BEACON, RESPAWN_ANCHOR, JUKEBOX, BELL, CAMPFIRE, SOUL_CAMPFIRE -> Kind.WORKSTATION;
            case REDSTONE_WIRE, REDSTONE_TORCH, REDSTONE_WALL_TORCH, REPEATER, COMPARATOR, LEVER, PISTON,
                 STICKY_PISTON, PISTON_HEAD, OBSERVER, REDSTONE_LAMP, REDSTONE_BLOCK, HOPPER, DROPPER, DISPENSER,
                 DAYLIGHT_DETECTOR, TARGET, NOTE_BLOCK, TRIPWIRE_HOOK, TRIPWIRE, SCULK_SENSOR,
                 CALIBRATED_SCULK_SENSOR, POWERED_RAIL, DETECTOR_RAIL, ACTIVATOR_RAIL, TNT, CRAFTER -> Kind.REDSTONE;
            case WHEAT, CARROTS, POTATOES, BEETROOTS, NETHER_WART, MELON_STEM, ATTACHED_MELON_STEM, PUMPKIN_STEM,
                 ATTACHED_PUMPKIN_STEM, SWEET_BERRY_BUSH, COCOA, TORCHFLOWER_CROP, PITCHER_CROP, SUGAR_CANE -> Kind.CROP;
            default -> name.endsWith("SHULKER_BOX") ? Kind.STORAGE
                : name.endsWith("_BUTTON") || name.endsWith("_PRESSURE_PLATE") ? Kind.REDSTONE
                : name.endsWith("_BED") ? Kind.BED
                : name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR") || name.endsWith("_FENCE_GATE") ? Kind.ENTRANCE
                : name.endsWith("_SIGN") ? Kind.SIGN
                : Kind.OTHER;
        };
    }

    public static String name(Material type) {
        return type.name().toLowerCase(Locale.ROOT);
    }

    /**
     * The scene in words, a section for each kind of thing. {@code contents}
     * says what was seen inside a container, by any of its cells, or is null
     * for one never opened.
     */
    public String describe(Function<Pos, String> contents) {
        List<String> lines = new ArrayList<>();
        List<Label> loose = new ArrayList<>(labels);
        section(lines, "Storage", storage(loose, contents));
        section(lines, "Workstations", List.of(joined(of(Kind.WORKSTATION))));
        section(lines, "Circuits", circuits());
        section(lines, "Crops", fields());
        section(lines, "Beds", List.of(joined(of(Kind.BED).stream().filter(bed -> !bed.state().contains("foot")).toList())));
        section(lines, "Doors and gates",
            List.of(joined(of(Kind.ENTRANCE).stream().filter(door -> !door.state().contains("upper")).toList())));
        section(lines, "Signs and frames", List.of(loose.stream()
            .map(label -> label.shows() + " at " + label.at()).collect(Collectors.joining("; "))));
        section(lines, "Creatures", herds());
        section(lines, "Other blocks in sight", List.of(others()));
        return lines.isEmpty() ? "Nothing but open air in sight." : String.join("\n", lines);
    }

    private List<String> storage(List<Label> loose, Function<Pos, String> contents) {
        List<List<Part>> boxes = new ArrayList<>();
        Map<Pos, Part> byPos = new HashMap<>();
        of(Kind.STORAGE).forEach(part -> byPos.put(part.pos(), part));
        Set<Pos> taken = new HashSet<>();
        for (Part part : of(Kind.STORAGE)) {
            if (!taken.add(part.pos())) {
                continue;
            }
            List<Part> cells = new ArrayList<>(List.of(part));
            Part other = part.partner() == null ? null : byPos.get(part.partner());
            if (other != null && taken.add(other.pos())) {
                cells.add(other);
            }
            boxes.add(cells);
        }
        Map<Integer, List<String>> shown = new HashMap<>();
        for (Label label : labels) {
            Relation best = null;
            int box = -1;
            for (int i = 0; i < boxes.size(); i++) {
                Relation relation = relation(label, boxes.get(i));
                if (relation != null && (best == null || relation.ordinal() < best.ordinal())) {
                    best = relation;
                    box = i;
                }
            }
            if (best != null) {
                shown.computeIfAbsent(box, i -> new ArrayList<>()).add(label.shows() + " " + best.words);
                loose.remove(label);
            }
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            List<Part> cells = boxes.get(i);
            Part first = cells.getFirst();
            List<String> facts = new ArrayList<>();
            facts.add((cells.size() == 2 ? "double " : "") + name(first.type()) + " at "
                + cells.stream().map(cell -> cell.pos().toString()).collect(Collectors.joining(" and "))
                + (first.state().isEmpty() ? "" : " (" + first.state() + ")"));
            cells.stream().map(cell -> names.get(cell.pos())).filter(name -> name != null).findFirst()
                .ifPresent(name -> facts.add("named \"" + name + "\""));
            facts.addAll(shown.getOrDefault(i, List.of()));
            String inside = cells.stream().map(cell -> contents.apply(cell.pos())).filter(seen -> seen != null)
                .findFirst().orElse("not opened yet");
            lines.add("- " + String.join(", ", facts) + "; " + inside);
        }
        return lines;
    }

    /** How a label sits against a container: hung on it, in the cell above it, or in a cell beside it. */
    private static Relation relation(Label label, List<Part> cells) {
        Relation best = null;
        for (Part cell : cells) {
            Pos pos = cell.pos();
            Relation relation = label.on().equals(pos) ? Relation.ON
                : label.at().equals(pos.offset(0, 1, 0)) ? Relation.ABOVE
                : label.at().manhattan(pos) == 1 ? Relation.BESIDE
                : null;
            if (relation != null && (best == null || relation.ordinal() < best.ordinal())) {
                best = relation;
            }
        }
        return best;
    }

    private List<String> circuits() {
        List<String> lines = new ArrayList<>();
        for (List<Part> circuit : groups(of(Kind.REDSTONE), (a, b) -> chebyshev(a.pos(), b.pos()) <= CIRCUIT_GAP)) {
            String shown = circuit.stream().limit(PARTS_SHOWN).map(Part::describe).collect(Collectors.joining("; "));
            int more = circuit.size() - PARTS_SHOWN;
            lines.add("- " + circuit.size() + (circuit.size() == 1 ? " part" : " parts") + " spanning " + span(circuit)
                + ": " + shown + (more > 0 ? "; and " + more + " more, scan it for the exact layout" : ""));
        }
        return lines;
    }

    private List<String> fields() {
        List<String> lines = new ArrayList<>();
        for (List<Part> field : groups(of(Kind.CROP), (a, b) -> chebyshev(a.pos(), b.pos()) <= 1)) {
            Map<String, int[]> plants = new TreeMap<>();
            for (Part plant : field) {
                int[] counts = plants.computeIfAbsent(name(plant.type()), type -> new int[2]);
                counts[0]++;
                if (plant.state().equals("ripe")) {
                    counts[1]++;
                }
            }
            lines.add("- " + plants.entrySet().stream()
                .map(entry -> entry.getValue()[0] + " " + entry.getKey() + " (" + entry.getValue()[1] + " ripe)")
                .collect(Collectors.joining(", ")) + " spanning " + span(field));
        }
        return lines;
    }

    /** Creatures alike in kind and details, together, nearest first. */
    private List<String> herds() {
        Map<String, List<Pos>> herds = new LinkedHashMap<>();
        for (Creature creature : creatures) {
            String key = creature.kind() + (creature.details().isEmpty() ? "" : " (" + creature.details() + ")");
            herds.computeIfAbsent(key, k -> new ArrayList<>()).add(creature.at());
        }
        List<String> lines = new ArrayList<>();
        herds.forEach((herd, where) -> lines.add("- " + where.size() + " " + herd + " at "
            + where.stream().limit(PLACES_SHOWN).map(Pos::toString).collect(Collectors.joining(", "))
            + (where.size() > PLACES_SHOWN ? " and " + (where.size() - PLACES_SHOWN) + " more" : "")));
        return lines;
    }

    private String others() {
        List<Map.Entry<Material, Tally>> sorted = others.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<Material, Tally> entry) -> entry.getValue().count()).reversed()
                .thenComparing(entry -> entry.getKey().name()))
            .toList();
        String shown = sorted.stream().limit(OTHERS_SHOWN)
            .map(entry -> entry.getValue().count() + " " + name(entry.getKey()) + " (nearest " + entry.getValue().nearest() + ")")
            .collect(Collectors.joining(", "));
        int more = sorted.size() - OTHERS_SHOWN;
        return shown + (more > 0 ? ", and " + more + " more kinds" : "");
    }

    private List<Part> of(Kind kind) {
        return parts.stream().filter(part -> kind(part.type()) == kind).toList();
    }

    private static String joined(List<Part> parts) {
        return parts.stream().map(Part::describe).collect(Collectors.joining("; "));
    }

    private static void section(List<String> lines, String title, List<String> entries) {
        List<String> filled = entries.stream().filter(entry -> !entry.isEmpty()).toList();
        if (filled.isEmpty()) {
            return;
        }
        if (filled.size() == 1 && !filled.getFirst().startsWith("- ")) {
            lines.add(title + ": " + filled.getFirst() + ".");
            return;
        }
        lines.add(title + ":");
        lines.addAll(filled);
    }

    /** Parts linked by {@code near}, directly or through others, in the order they were given. */
    private static List<List<Part>> groups(List<Part> parts, BiPredicate<Part, Part> near) {
        List<List<Part>> groups = new ArrayList<>();
        Set<Part> grouped = new HashSet<>();
        for (Part start : parts) {
            if (!grouped.add(start)) {
                continue;
            }
            List<Part> group = new ArrayList<>();
            Deque<Part> open = new ArrayDeque<>(List.of(start));
            while (!open.isEmpty()) {
                Part part = open.poll();
                group.add(part);
                for (Part other : parts) {
                    if (!grouped.contains(other) && near.test(part, other)) {
                        grouped.add(other);
                        open.add(other);
                    }
                }
            }
            groups.add(group);
        }
        return groups;
    }

    /** The corners of the box around the parts, ready to pass to a scan. */
    private static String span(List<Part> parts) {
        Pos low = parts.getFirst().pos();
        Pos high = low;
        for (Part part : parts) {
            Pos pos = part.pos();
            low = new Pos(Math.min(low.x(), pos.x()), Math.min(low.y(), pos.y()), Math.min(low.z(), pos.z()));
            high = new Pos(Math.max(high.x(), pos.x()), Math.max(high.y(), pos.y()), Math.max(high.z(), pos.z()));
        }
        return low + " to " + high;
    }

    private static int chebyshev(Pos a, Pos b) {
        return Math.max(Math.abs(a.x() - b.x()), Math.max(Math.abs(a.y() - b.y()), Math.abs(a.z() - b.z())));
    }
}
