package dev.minegoon.trips;

import java.util.ArrayList;
import java.util.List;

/**
 * What the helper did on its own, without being asked: fights, getaways,
 * stopping to heal. Read out with the next receipt, so the model knows why
 * its helper is hurt, hungry, or somewhere else.
 */
public final class Diary {

    private static final int KEPT = 8;

    private final List<String> entries = new ArrayList<>();
    private int dropped;

    /** Writes an entry, unless it is the one just written. */
    public synchronized void write(String entry) {
        if (!entries.isEmpty() && entries.getLast().equals(entry)) {
            return;
        }
        if (entries.size() == KEPT) {
            entries.removeFirst();
            dropped++;
        }
        entries.add(entry);
    }

    /** Everything written since the last read, oldest first, or empty. */
    public synchronized String read() {
        String text = (dropped > 0 ? dropped + " earlier things; " : "") + String.join("; ", entries);
        entries.clear();
        dropped = 0;
        return text;
    }
}
