package dev.minegoon.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * How the blocks in a box changed tick by tick, as text: the way to see a
 * circuit work, such as how long a pulse lasts or how fast a clock runs.
 */
public final class Timeline {

    /** Ticks with changes listed one by one; a clock's later ticks are told by its rhythm instead. */
    static final int MAX_LINES = 40;

    /** The blocks of the box at one tick, as data such as "repeater[delay=2,facing=north]". */
    public record Frame(int tick, Map<Pos, String> blocks) {
    }

    private Timeline() {
    }

    /** What changed from the first frame on. Ticks count from the first frame. */
    public static String describe(List<Frame> frames) {
        int start = frames.getFirst().tick();
        Map<Pos, String> last = new HashMap<>(frames.getFirst().blocks());
        Map<Pos, List<Integer>> reachedLast = new LinkedHashMap<>();
        Map<Pos, String> end = frames.getLast().blocks();
        List<String> lines = new ArrayList<>();
        int ticksWithChanges = 0;
        for (Frame frame : frames.subList(1, frames.size())) {
            List<String> changes = new ArrayList<>();
            frame.blocks().forEach((pos, now) -> {
                String was = last.put(pos, now);
                if (was != null && !was.equals(now)) {
                    changes.add(change(pos, was, now));
                    if (now.equals(end.get(pos))) {
                        reachedLast.computeIfAbsent(pos, key -> new ArrayList<>()).add(frame.tick() - start);
                    }
                }
            });
            if (!changes.isEmpty()) {
                ticksWithChanges++;
                if (lines.size() < MAX_LINES) {
                    lines.add("tick " + (frame.tick() - start) + ": " + String.join("; ", changes));
                }
            }
        }
        int watched = frames.getLast().tick() - start;
        if (lines.isEmpty()) {
            return "Watched " + watched + " ticks; nothing changed.";
        }
        StringBuilder text = new StringBuilder("Watched " + watched + " ticks (20 to a second). Changes:\n")
            .append(String.join("\n", lines));
        if (ticksWithChanges > lines.size()) {
            text.append("\n...and changes on ").append(ticksWithChanges - lines.size()).append(" more ticks.");
        }
        List<String> rhythms = new ArrayList<>();
        reachedLast.forEach((pos, ticks) -> rhythm(ticks).ifPresent(every ->
            rhythms.add(name(last.get(pos)) + " at " + pos + " every " + every + " ticks")));
        if (!rhythms.isEmpty()) {
            text.append("\nRepeating: ").append(String.join("; ", rhythms)).append('.');
        }
        return text.toString();
    }

    /** "lit=true" when only properties changed, or the whole new block when it became another. */
    static String change(Pos pos, String was, String now) {
        if (!name(was).equals(name(now))) {
            return now + " at " + pos + " (was " + was + ")";
        }
        Map<String, String> before = properties(was);
        List<String> changed = new ArrayList<>();
        properties(now).forEach((key, value) -> {
            if (!value.equals(before.get(key))) {
                changed.add(key + "=" + value);
            }
        });
        return name(now) + " at " + pos + " " + String.join(",", changed);
    }

    /**
     * How often a block comes back to the state it ends in, when the last
     * three times or more are evenly spaced. A clock often starts unevenly,
     * so only the end has to keep the beat.
     */
    static Optional<Integer> rhythm(List<Integer> ticks) {
        int last = ticks.size() - 1;
        if (last < 2) {
            return Optional.empty();
        }
        int gap = ticks.get(last) - ticks.get(last - 1);
        return ticks.get(last - 1) - ticks.get(last - 2) == gap ? Optional.of(gap) : Optional.empty();
    }

    private static String name(String data) {
        int bracket = data.indexOf('[');
        return bracket < 0 ? data : data.substring(0, bracket);
    }

    private static Map<String, String> properties(String data) {
        Map<String, String> properties = new LinkedHashMap<>();
        int bracket = data.indexOf('[');
        if (bracket < 0) {
            return properties;
        }
        for (String pair : data.substring(bracket + 1, data.length() - 1).split(",")) {
            int equals = pair.indexOf('=');
            properties.put(pair.substring(0, equals), pair.substring(equals + 1));
        }
        return properties;
    }
}
