package dev.minegoon.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Something to build, written the way scan writes a box (see {@link Layout}):
 * a key from symbols to blocks, then one layer per height from the bottom up,
 * rows going south and cells going east. Cells are kept by their offset from
 * the low north-west corner, so a scan of one place builds in another. Air and
 * hidden cells are left as they are, so a build never clears what is around it.
 */
public record Blueprint(Map<Pos, String> cells) {

    /** What a builder sets when placing a block. The rest, such as powered or lit, the block works out itself. */
    private static final Set<String> SET_BY_PLACING = Set.of("facing", "axis", "rotation", "face", "half", "type",
        "hinge", "delay", "mode", "attachment");

    /** States a block gets by being right-clicked after it is placed, and how many clicks at most it takes. */
    public static final Set<String> SET_BY_CLICKING = Set.of("delay", "mode", "inverted");
    public static final int MOST_CLICKS = 4;

    public Blueprint {
        cells = Map.copyOf(cells);
    }

    /** Reads a layout; lines starting with # and the "From ..." line scan puts first are skipped. */
    public static Blueprint parse(String text) {
        Map<String, String> key = new HashMap<>(Map.of(Layout.AIR, "air", Layout.HIDDEN, "hidden"));
        Map<Pos, String> cells = new LinkedHashMap<>();
        int layer = -1;
        int row = 0;
        for (String raw : text.strip().split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("From ")) {
                continue;
            }
            if (line.startsWith("Key:")) {
                for (String entry : splitKey(line.substring(4))) {
                    String[] parts = entry.strip().split(" ", 2);
                    if (parts.length != 2 || parts[1].isBlank()) {
                        throw new IllegalArgumentException("the key entry \"" + entry.strip()
                            + "\" should be a symbol, a space, and a block");
                    }
                    key.put(parts[0], parts[1].strip().replace("minecraft:", ""));
                }
            } else if (line.matches("y -?\\d+:")) {
                layer++;
                row = 0;
            } else if (layer < 0) {
                throw new IllegalArgumentException("a row came before the first \"y N:\" line: " + line);
            } else {
                String[] symbols = line.split("\\s+");
                for (int x = 0; x < symbols.length; x++) {
                    String block = key.get(symbols[x]);
                    if (block == null) {
                        throw new IllegalArgumentException("\"" + symbols[x] + "\" in layer " + (layer + 1) + ", row "
                            + (row + 1) + " is not in the key");
                    }
                    if (!symbols[x].equals(Layout.AIR) && !symbols[x].equals(Layout.HIDDEN)) {
                        cells.put(new Pos(x, layer, row), block);
                    }
                }
                row++;
            }
        }
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("it has no blocks to build: give a Key line and \"y N:\" layers of rows");
        }
        return new Blueprint(cells);
    }

    /**
     * Whether {@code have} counts as built for {@code want}: the same block,
     * set the same in every state {@code want} names that a builder sets.
     */
    public static boolean built(String want, String have) {
        if (!BlockText.name(want).equals(BlockText.name(have))) {
            return false;
        }
        Map<String, String> got = BlockText.states(have);
        return BlockText.states(want).entrySet().stream()
            .filter(state -> SET_BY_PLACING.contains(state.getKey()))
            .allMatch(state -> state.getValue().equals(got.get(state.getKey())));
    }

    /** One cell past the far corner: how far the build reaches east, up and south. */
    public Pos size() {
        int x = 0;
        int y = 0;
        int z = 0;
        for (Pos cell : cells.keySet()) {
            x = Math.max(x, cell.x() + 1);
            y = Math.max(y, cell.y() + 1);
            z = Math.max(z, cell.z() + 1);
        }
        return new Pos(x, y, z);
    }

    /** Splits "a stone, b repeater[delay=2,facing=west]" at the commas outside brackets. */
    private static List<String> splitKey(String text) {
        List<String> entries = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                entries.add(text.substring(start, i));
                start = i + 1;
            }
        }
        entries.add(text.substring(start));
        return entries.stream().filter(entry -> !entry.isBlank()).toList();
    }
}
