package dev.minegoon.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * How the blocks in a box changed tick by tick, as text: the way to see a
 * circuit work, such as how long a pulse lasts or how fast a clock runs.
 */
public final class Timeline {

    /** Ticks with changes listed one by one; a clock's later ticks are told by its rhythm instead. */
    static final int MAX_LINES = 40;
    /** Layer by layer, rows north to south, cells west to east, as scans and blueprints read. */
    private static final Comparator<Pos> READING_ORDER =
        Comparator.comparingInt(Pos::y).thenComparingInt(Pos::z).thenComparingInt(Pos::x);

    /** The blocks of the box at one tick, as data such as "repeater[delay=2,facing=north]". */
    public record Frame(int tick, Map<Pos, String> blocks) {
    }

    private Timeline() {
    }

    /** What changed from the first frame on. Ticks count from the first frame. */
    public static String describe(List<Frame> frames) {
        int start = frames.getFirst().tick();
        Map<Pos, String> last = new HashMap<>(frames.getFirst().blocks());
        Map<Pos, List<Integer>> reachedLast = new TreeMap<>(READING_ORDER);
        Map<Pos, String> end = frames.getLast().blocks();
        List<Pos> cells = last.keySet().stream().sorted(READING_ORDER).toList();
        List<String> lines = new ArrayList<>();
        int ticksWithChanges = 0;
        for (Frame frame : frames.subList(1, frames.size())) {
            List<String> changes = new ArrayList<>();
            for (Pos pos : cells) {
                String now = frame.blocks().get(pos);
                String was = last.put(pos, now);
                if (!was.equals(now)) {
                    changes.add(change(pos, was, now));
                    if (now.equals(end.get(pos))) {
                        reachedLast.computeIfAbsent(pos, key -> new ArrayList<>()).add(frame.tick() - start);
                    }
                }
            }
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
            rhythms.add(BlockText.name(last.get(pos)) + " at " + pos + " every " + every + " ticks")));
        if (!rhythms.isEmpty()) {
            text.append("\nRepeating: ").append(String.join("; ", rhythms)).append('.');
        }
        return text.toString();
    }

    /** "lit=true" when only states changed, or the whole new block when it became another. */
    static String change(Pos pos, String was, String now) {
        if (!BlockText.name(was).equals(BlockText.name(now))) {
            return now + " at " + pos + " (was " + was + ")";
        }
        Map<String, String> before = BlockText.states(was);
        List<String> changed = new ArrayList<>();
        BlockText.states(now).forEach((key, value) -> {
            if (!value.equals(before.get(key))) {
                changed.add(key + "=" + value);
            }
        });
        return BlockText.name(now) + " at " + pos + " " + String.join(",", changed);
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
}
