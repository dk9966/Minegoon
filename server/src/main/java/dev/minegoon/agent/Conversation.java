package dev.minegoon.agent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** The chat the helper heard and said lately, newest last. Lines arrive on many threads. */
public final class Conversation {

    /** One chat line. {@code helper}: the helper said it, under {@code speaker}, its name at the time. */
    public record Line(String speaker, String text, boolean helper) {

        @Override
        public String toString() {
            return speaker + ": " + text;
        }
    }

    private static final int RECENT = 8;

    private final Deque<Line> lines = new ArrayDeque<>();

    /** Adds what a player said and returns the lines that came before it. */
    public List<Line> heard(String speaker, String text) {
        return add(new Line(speaker, text, false));
    }

    public void said(String helper, String text) {
        add(new Line(helper, text, true));
    }

    private synchronized List<Line> add(Line line) {
        List<Line> before = List.copyOf(lines);
        lines.addLast(line);
        if (lines.size() > RECENT) {
            lines.removeFirst();
        }
        return before;
    }
}
