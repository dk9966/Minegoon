package dev.minegoon.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The exact blocks in a box, one layer per height, as text a model can read
 * cell by cell. A blueprint to build from is written the same way, so what the
 * helper scans it can rebuild.
 */
public final class Layout {

    public static final int MAX_SIDE = 32;
    public static final int MAX_CELLS = 4096;
    public static final String AIR = ".";
    public static final String HIDDEN = "?";
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private Layout() {
    }

    /** Why the box from {@code a} to {@code b} is too big to scan, if it is. */
    public static Optional<String> problem(Pos a, Pos b) {
        int dx = Math.abs(a.x() - b.x()) + 1;
        int dy = Math.abs(a.y() - b.y()) + 1;
        int dz = Math.abs(a.z() - b.z()) + 1;
        if (Math.max(dx, Math.max(dy, dz)) > MAX_SIDE || dx * dy * dz > MAX_CELLS) {
            return Optional.of("That box is " + dx + " by " + dy + " by " + dz + "; scan at most " + MAX_SIDE
                + " along a side and " + MAX_CELLS + " blocks in all, in pieces if need be.");
        }
        return Optional.empty();
    }

    /**
     * The box from {@code a} to {@code b}, in any order. {@code block} gives a
     * block's data, such as "repeater[delay=2,facing=north]", "air" for empty
     * space, or null for a block the helper cannot see.
     */
    public static String describe(Pos a, Pos b, Function<Pos, String> block) {
        Pos low = new Pos(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()));
        Pos high = new Pos(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
        Map<String, String> symbols = new LinkedHashMap<>();
        List<String> layers = new ArrayList<>();
        for (int y = low.y(); y <= high.y(); y++) {
            List<String> rows = new ArrayList<>();
            for (int z = low.z(); z <= high.z(); z++) {
                List<String> row = new ArrayList<>();
                for (int x = low.x(); x <= high.x(); x++) {
                    String data = block.apply(new Pos(x, y, z));
                    row.add(data == null ? HIDDEN
                        : data.equals("air") ? AIR
                        : symbols.computeIfAbsent(data, key -> symbol(symbols.size())));
                }
                rows.add(String.join(" ", row));
            }
            layers.add("y " + y + ":\n" + String.join("\n", rows));
        }
        List<String> key = new ArrayList<>(List.of(AIR + " air", HIDDEN + " hidden"));
        symbols.forEach((data, symbol) -> key.add(symbol + " " + data));
        return "From " + low + " to " + high + ". One layer per y, rows go south from z " + low.z()
            + ", cells go east from x " + low.x() + ".\nKey: " + String.join(", ", key) + "\n"
            + String.join("\n", layers);
    }

    /** a to Z, then a1 to Z1, and so on: never runs out. */
    static String symbol(int index) {
        int round = index / LETTERS.length();
        return LETTERS.charAt(index % LETTERS.length()) + (round == 0 ? "" : String.valueOf(round));
    }
}
