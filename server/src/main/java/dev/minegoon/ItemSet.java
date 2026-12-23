package dev.minegoon;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.Tag;

/**
 * Items that are interchangeable for a need, such as any planks for a crafting
 * table. A single item is a set of one.
 */
public record ItemSet(Set<Material> members) {

    private static final String SET_PREFIX = "set|";

    /** Common names from route plans, chat, and older data packs. */
    private static final Map<String, String> ALIASES = Map.ofEntries(
        Map.entry("RAW_BEEF", "BEEF"),
        Map.entry("EYE_OF_ENDER", "ENDER_EYE"),
        Map.entry("GOLD_HELMET", "GOLDEN_HELMET"),
        Map.entry("GOLD_CHESTPLATE", "GOLDEN_CHESTPLATE"),
        Map.entry("GOLD_LEGGINGS", "GOLDEN_LEGGINGS"),
        Map.entry("GOLD_BOOTS", "GOLDEN_BOOTS"));

    public ItemSet {
        if (members.isEmpty()) {
            throw new IllegalArgumentException("empty item set");
        }
        members = Set.copyOf(EnumSet.copyOf(members));
    }

    public static ItemSet of(Material material) {
        return new ItemSet(Set.of(material));
    }

    public static ItemSet of(Collection<Material> materials) {
        return new ItemSet(Set.copyOf(materials));
    }

    public boolean contains(Material material) {
        return members.contains(material);
    }

    public boolean containsAll(ItemSet other) {
        return members.containsAll(other.members);
    }

    public boolean intersects(ItemSet other) {
        for (Material member : members) {
            if (other.contains(member)) {
                return true;
            }
        }
        return false;
    }

    public ItemSet union(ItemSet other) {
        EnumSet<Material> all = EnumSet.copyOf(members);
        all.addAll(other.members);
        return new ItemSet(all);
    }

    public boolean single() {
        return members.size() == 1;
    }

    /** Lowest-ordinal member, so the choice is stable. */
    public Material first() {
        return EnumSet.copyOf(members).iterator().next();
    }

    /**
     * "diamond", or "any log" after the most common last word, such as oak_log
     * and birch_log. Ties go to a word that is an item on its own, like cobblestone.
     */
    public String name() {
        if (single()) {
            return key(first());
        }
        Map<String, Long> lastWords = members.stream()
            .map(material -> material.name().substring(material.name().lastIndexOf('_') + 1))
            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        Comparator<String> preference = Comparator.<String>comparingLong(lastWords::get)
            .thenComparing(word -> members.stream().anyMatch(member -> member.name().equals(word)))
            .thenComparing(Comparator.reverseOrder());
        return "any " + Collections.max(lastWords.keySet(), preference).toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return members.stream().map(ItemSet::key).sorted().collect(Collectors.joining(",", "[", "]"));
    }

    public static String key(Material material) {
        return material.name().toLowerCase(Locale.ROOT);
    }

    /** Readable label for chat, e.g. {@code oak logs} not {@code oak_log}. */
    public static String displayName(Material material) {
        String id = key(material);
        if (id.endsWith("_log")) {
            return id.substring(0, id.length() - 4).replace('_', ' ') + " logs";
        }
        if (id.endsWith("_planks")) {
            return id.substring(0, id.length() - 7).replace('_', ' ') + " planks";
        }
        return id.replace('_', ' ');
    }

    /** Count plus a readable name for a single-item goal. */
    public String describeGoal(int count) {
        if (single()) {
            String name = displayName(first());
            if (count == 1 && name.endsWith(" logs")) {
                name = name.substring(0, name.length() - 1);
            }
            return count + " " + name;
        }
        return count + " " + name();
    }

    /** Turns chat words such as "Diamonds", "potatoes" or "oak log" into an item, if one exists. */
    public static Material parse(String words) {
        return resolve(words).filter(ItemSet::single).map(ItemSet::first).orElse(null);
    }

    /**
     * Resolves a player or harness name to one item or an interchangeable family
     * (any log, any planks, any wool color, and similar).
     */
    public static Optional<ItemSet> resolve(String words) {
        if (words == null || words.isBlank()) {
            return Optional.empty();
        }
        String name = words.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace("MINECRAFT:", "");
        name = ALIASES.getOrDefault(name, name);
        for (String candidate : List.of(name, name.replaceFirst("S$", ""), name.replaceFirst("ES$", ""))) {
            Material material = Material.getMaterial(candidate);
            if (material != null && material.isItem() && !material.isAir() && !material.isLegacy()) {
                return Optional.of(ItemSet.of(material));
            }
        }
        return family(name.toLowerCase(Locale.ROOT));
    }

    /** One concrete item for trip-setup fixtures when a family name is given. */
    public static Material materialForSetup(String name) {
        return resolve(name).map(ItemSet::first).orElse(null);
    }

    public String storageKey() {
        if (single()) {
            return first().name();
        }
        return SET_PREFIX + members.stream().map(Material::name).sorted().collect(Collectors.joining(","));
    }

    public static ItemSet fromStorage(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("empty goal key");
        }
        if (key.startsWith(SET_PREFIX)) {
            String[] parts = key.substring(SET_PREFIX.length()).split(",");
            EnumSet<Material> materials = EnumSet.noneOf(Material.class);
            for (String part : parts) {
                materials.add(Material.valueOf(part));
            }
            return new ItemSet(materials);
        }
        return ItemSet.of(Material.valueOf(key));
    }

    private static Optional<ItemSet> family(String norm) {
        Optional<ItemSet> fromTag = switch (norm) {
            case "log", "logs" -> tag(Tag.LOGS);
            case "plank", "planks" -> tag(Tag.PLANKS);
            case "wool" -> tag(Tag.WOOL);
            case "sapling", "saplings" -> tag(Tag.SAPLINGS);
            case "boat", "boats" -> tag(Tag.ITEMS_BOATS);
            case "door", "doors" -> tag(Tag.WOODEN_DOORS);
            case "trapdoor", "trapdoors" -> tag(Tag.WOODEN_TRAPDOORS);
            case "fence", "fences" -> tag(Tag.WOODEN_FENCES);
            case "button", "buttons" -> tag(Tag.WOODEN_BUTTONS);
            case "pressure_plate", "pressure_plates" -> tag(Tag.WOODEN_PRESSURE_PLATES);
            case "sign", "signs" -> tag(Tag.ALL_SIGNS);
            case "slab", "slabs" -> tag(Tag.WOODEN_SLABS);
            case "stairs", "stair", "wooden_stairs" -> tag(Tag.WOODEN_STAIRS);
            case "leaves", "leaf" -> tag(Tag.LEAVES);
            case "carpet", "carpets" -> tag(Tag.WOOL_CARPETS);
            default -> Optional.empty();
        };
        if (fromTag.isPresent()) {
            return fromTag;
        }
        if (norm.endsWith("_log") || norm.endsWith("_logs")) {
            return tag(Tag.LOGS);
        }
        if (norm.endsWith("_planks") || norm.endsWith("_plank")) {
            return tag(Tag.PLANKS);
        }
        return Optional.empty();
    }

    private static Optional<ItemSet> tag(Tag<Material> tag) {
        Set<Material> items = tag.getValues().stream()
            .filter(Material::isItem)
            .filter(material -> !material.isLegacy())
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(Material.class)));
        if (items.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ItemSet(items));
    }
}