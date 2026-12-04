package dev.minegoon.lab;

import com.google.gson.Gson;
import dev.minegoon.world.Pos;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.logging.Logger;
import org.bukkit.Bukkit;

/**
 * A lab trip's flight record: one JSON line per tick of movement and one per
 * thing that happened, written while a trip is being recorded and nowhere else.
 * Every line carries the server tick; event lines also carry the wall clock, so
 * they line up with the job log. Any thread may write.
 */
public final class Trace {

    /** Never records. Used off the lab server, and where nothing is traced. */
    public static final Trace OFF = new Trace(null);

    private final Logger log;
    private final Gson gson = new Gson();
    private final List<BiConsumer<String, Map<String, Object>>> watchers = new CopyOnWriteArrayList<>();
    private BufferedWriter out;
    private String id = "";

    public Trace(Logger log) {
        this.log = log;
    }

    public synchronized boolean on() {
        return out != null;
    }

    /** The trip being recorded, or the last one. */
    public synchronized String id() {
        return id;
    }

    /** Starts a fresh file, replacing whatever trace was being written. */
    public synchronized void start(Path file, String id, String world) throws IOException {
        if (log == null) {
            throw new IOException("tracing is off on this server");
        }
        stop();
        Files.createDirectories(file.getParent());
        out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        this.id = id;
        event("start", "id", id, "world", world);
    }

    public synchronized void stop() {
        if (out == null) {
            return;
        }
        event("stop");
        try {
            out.close();
        } catch (IOException e) {
            log.warning("Could not close the trace: " + e.getMessage());
        }
        out = null;
    }

    /** A movement sample. Kept short: there is one every tick. */
    void pose(Map<String, Object> fields) {
        write(fields, false);
    }

    /** Something that happened, as name and value pairs after its kind. */
    public void event(String kind, Object... pairs) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("k", kind);
        line.putAll(fields(pairs));
        write(line, true);
    }

    /**
     * Something went wrong here that is worth a look: a walk gave up, the helper
     * died, work stalled. Besides the line, whoever watches for trouble is told,
     * whether or not a trip is being recorded, so the ground can be kept.
     */
    public void trouble(String why, Object... pairs) {
        Map<String, Object> fields = fields(pairs);
        event("trouble", "why", why, "about", fields);
        watchers.forEach(watcher -> watcher.accept(why, fields));
    }

    public void watch(BiConsumer<String, Map<String, Object>> watcher) {
        watchers.add(watcher);
    }

    /** A block position as the short list every line uses. */
    public static int[] at(Pos pos) {
        return new int[] {pos.x(), pos.y(), pos.z()};
    }

    private static Map<String, Object> fields(Object... pairs) {
        if (pairs.length % 2 != 0) {
            throw new IllegalArgumentException("trace fields come in name and value pairs");
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            fields.put((String) pairs[i], pairs[i + 1]);
        }
        return fields;
    }

    private synchronized void write(Map<String, Object> fields, boolean clock) {
        if (out == null) {
            return;
        }
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("t", Bukkit.getCurrentTick());
        if (clock) {
            line.put("ms", System.currentTimeMillis());
        }
        line.putAll(fields);
        try {
            out.write(gson.toJson(line));
            out.newLine();
        } catch (IOException e) {
            log.warning("Trace stopped, could not write: " + e.getMessage());
            out = null;
        }
    }
}
