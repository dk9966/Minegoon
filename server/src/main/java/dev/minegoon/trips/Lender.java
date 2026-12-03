package dev.minegoon.trips;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import org.bukkit.Material;

/** Weapons, tools, and gear, sorted into the kinds a helper wants one of. */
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
    }

    private Lender() {
    }

    public static Optional<Kind> kindOf(Material item) {
        return Arrays.stream(Kind.values()).filter(kind -> kind.holds(item)).findFirst();
    }
}
