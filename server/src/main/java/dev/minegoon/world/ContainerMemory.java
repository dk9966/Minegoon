package dev.minegoon.world;

import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.bukkit.Material;

/**
 * What the helper last saw inside each container it opened, so a survey can
 * say so without opening them all again. Kept until the server stops: players
 * change containers anyway, so the age of each memory is part of it.
 */
public final class ContainerMemory {

    private static final int KINDS_SHOWN = 12;
    private static final long MINUTE_MS = 60_000;

    private record Cell(String world, Pos pos) {
    }

    private record Seen(String contents, long at) {
    }

    private final Map<Cell, Seen> seen = new ConcurrentHashMap<>();

    /** Remembers what is in the container made of {@code cells}, such as both halves of a double chest. */
    public void saw(String world, Collection<Pos> cells, Map<Material, Integer> items) {
        Seen memory = new Seen(contents(items), System.currentTimeMillis());
        cells.forEach(pos -> seen.put(new Cell(world, pos), memory));
    }

    /** What was in the container at {@code pos} and how long ago, or null if it was never opened. */
    public String recall(String world, Pos pos) {
        Seen memory = seen.get(new Cell(world, pos));
        if (memory == null) {
            return null;
        }
        long minutes = (System.currentTimeMillis() - memory.at()) / MINUTE_MS;
        return memory.contents() + " (opened " + (minutes == 0 ? "just now" : minutes + " min ago") + ")";
    }

    /** Items most first, such as "holds 23 diamond, 4 emerald", or "is empty". */
    public static String contents(Map<Material, Integer> items) {
        return items.isEmpty() ? "is empty" : "holds " + list(items);
    }

    /** Items most first, such as "23 diamond, 4 emerald". */
    public static String list(Map<Material, Integer> items) {
        String shown = items.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<Material, Integer> entry) -> entry.getValue()).reversed()
                .thenComparing(entry -> entry.getKey().name()))
            .limit(KINDS_SHOWN)
            .map(entry -> entry.getValue() + " " + Scene.name(entry.getKey()))
            .collect(Collectors.joining(", "));
        int more = items.size() - KINDS_SHOWN;
        return shown + (more > 0 ? ", and " + more + " more kinds" : "");
    }
}
