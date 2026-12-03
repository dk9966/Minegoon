package dev.minegoon.trips;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Material;

/**
 * Weapons, tools, and gear, sorted into the kinds a helper wants one of, and
 * what a player could spare of each. The player always keeps their best of a
 * kind. What else they carry of it is spare. Someone carrying diamond likely
 * still has the iron they had before in a chest, and someone with one shield
 * or bucket likely has another.
 */
public final class Lender {

    /** A kind of gear: every item whose id ends in _NAME, or only the ids given. */
    public enum Kind {
        SWORD, AXE, PICKAXE, SHOVEL, HOE, BOW("BOW"), SHIELD("SHIELD"), HELMET, CHESTPLATE, LEGGINGS, BOOTS,
        BUCKET("BUCKET", "WATER_BUCKET");

        private final Set<String> ids;

        Kind(String... ids) {
            this.ids = Set.of(ids);
        }

        public boolean holds(Material item) {
            return ids.isEmpty() ? item.name().endsWith("_" + name()) : ids.contains(item.name());
        }

        public String key() {
            return name().toLowerCase();
        }

        boolean armor() {
            return this == HELMET || this == CHESTPLATE || this == LEGGINGS || this == BOOTS;
        }
    }

    /** Best first. An item of no tier, such as a turtle helmet, ranks last. */
    private static final List<String> TIERS = List.of("NETHERITE", "DIAMOND", "IRON", "COPPER", "CHAINMAIL", "STONE",
        "GOLDEN", "LEATHER", "WOODEN");
    private static final Comparator<Material> BEST_FIRST = Comparator.comparingInt(Lender::rank);

    /**
     * What a player carries of one kind: {@code best}, which they keep, or
     * null when they carry none; {@code spares}, best first; and
     * {@code stored}, one they likely keep in a chest, or null.
     */
    public record Holding(Kind kind, Material best, Map<Material, Integer> spares, Material stored) {

        public String describe() {
            if (best == null) {
                return kind.key() + ": they carry none";
            }
            String line = kind.key() + ": they keep their " + key(best);
            line += spares.isEmpty() ? "; nothing spare" : "; spare: " + spares.entrySet().stream()
                .map(spare -> spare.getValue() + " " + key(spare.getKey())).collect(Collectors.joining(", "));
            return stored == null ? line : line + "; they may keep a " + key(stored) + " in a chest";
        }
    }

    private Lender() {
    }

    public static Optional<Kind> kindOf(Material item) {
        return Arrays.stream(Kind.values()).filter(kind -> kind.holds(item)).findFirst();
    }

    /** What the player carries of each wanted kind, in the order of the kinds. */
    public static List<Holding> gear(Map<Material, Integer> theirs, Set<Kind> wanted) {
        List<Holding> holdings = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (!wanted.contains(kind)) {
                continue;
            }
            List<Material> items = theirs.keySet().stream().filter(kind::holds).sorted(BEST_FIRST).toList();
            if (items.isEmpty()) {
                holdings.add(new Holding(kind, null, Map.of(), null));
                continue;
            }
            Material best = items.getFirst();
            Map<Material, Integer> spares = new LinkedHashMap<>();
            for (Material item : items) {
                int spare = theirs.get(item) - (item == best ? 1 : 0);
                if (spare > 0) {
                    spares.put(item, spare);
                }
            }
            holdings.add(new Holding(kind, best, spares, spares.isEmpty() ? stored(kind, best) : null));
        }
        return holdings;
    }

    /** The one a player with {@code best} likely put in a chest: the tier below, or another shield or bucket. */
    private static Material stored(Kind kind, Material best) {
        if (kind == Kind.SHIELD || kind == Kind.BUCKET) {
            return best;
        }
        String below = switch (tier(best)) {
            case "NETHERITE" -> "DIAMOND";
            case "DIAMOND" -> "IRON";
            case "IRON" -> kind.armor() ? null : "STONE";
            default -> null;
        };
        return below == null ? null : Material.getMaterial(below + "_" + kind.name());
    }

    private static int rank(Material item) {
        int rank = TIERS.indexOf(tier(item));
        return rank < 0 ? TIERS.size() : rank;
    }

    private static String tier(Material item) {
        int split = item.name().indexOf('_');
        return split < 0 ? "" : item.name().substring(0, split);
    }

    private static String key(Material item) {
        return item.name().toLowerCase();
    }
}
