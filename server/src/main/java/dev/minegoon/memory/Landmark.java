package dev.minegoon.memory;

import dev.minegoon.world.Pos;

/** A remembered place the helper can navigate back to hours later. */
public record Landmark(String name, Kind kind, String world, double x, double y, double z, String note, String source,
                       long updatedAt) {

    public enum Kind {
        BASE, CAMP, PORTAL, VILLAGE, RESOURCE, STRUCTURE, DEATH, OTHER;

        public static Kind parse(String text) {
            if (text == null || text.isBlank()) {
                return OTHER;
            }
            try {
                return valueOf(text.toUpperCase());
            } catch (IllegalArgumentException ignored) {
                return OTHER;
            }
        }
    }

    public Pos at() {
        return new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    /** Blocks from {@code feet} on the horizontal plane, or -1 when worlds differ. */
    public int blocksAway(Pos feet, String feetWorld) {
        if (!world.equals(feetWorld)) {
            return -1;
        }
        return (int) Math.round(Math.sqrt(feet.distanceSquared(at())));
    }

    public String line(Pos feet, String feetWorld) {
        int away = blocksAway(feet, feetWorld);
        String dist = away < 0 ? "another dimension" : away + " blocks";
        String extra = note.isBlank() ? "" : " — " + note;
        return kind.name().toLowerCase() + " " + name + " at "
            + (int) x + " " + (int) y + " " + (int) z + " (" + dist + ")" + extra;
    }
}