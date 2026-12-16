package dev.minegoon.memory;

import dev.minegoon.Database;
import dev.minegoon.jobs.Mission;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Structures;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.bukkit.Location;

/**
 * Long-play memory in SQLite: named places, a failure index, chapter summaries,
 * and pinned notes. Every model call gets a fresh slice of this, never a growing
 * transcript.
 */
public final class Notebook {

    static final int MAX_LANDMARKS_SHOWN = 12;
    static final int MAX_FAILURES_SHOWN = 6;
    static final int MAX_PINNED = 8;
    static final int LOG_LINES_BEFORE_CHAPTER = 24;
    static final int LOG_LINES_KEPT_RAW = 14;
    static final int MAX_LANDMARKS_STORED = 96;
    private static final int MERGE_BLOCKS = 8;

    private final Database db;
    private final java.util.function.LongSupplier clock;

    public Notebook(Database db, java.util.function.LongSupplier clock) {
        this.db = db;
        this.clock = clock;
    }

  public Notebook(Database db) {
      this(db, System::currentTimeMillis);
  }

    public synchronized void remember(Landmark landmark) {
        long now = clock.getAsLong();
        db.update("""
            INSERT INTO landmarks(name, kind, world, x, y, z, note, source, updated_at)
            VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(world, name) DO UPDATE SET
              kind=excluded.kind, x=excluded.x, y=excluded.y, z=excluded.z,
              note=excluded.note, source=excluded.source, updated_at=excluded.updated_at
            """, landmark.name(), landmark.kind().name(), landmark.world(), landmark.x(), landmark.y(),
            landmark.z(), landmark.note(), landmark.source(), now);
        trimLandmarks();
    }

    public synchronized void rememberStructure(Structures.Sighting sighting, String world) {
        remember(new Landmark(structureName(sighting.name()), Landmark.Kind.STRUCTURE, world, sighting.at().x(),
            sighting.at().y(), sighting.at().z(), "", "seen", clock.getAsLong()));
    }

    public synchronized void rememberDeath(Location spot, String cause) {
        String world = spot.getWorld().getName();
        String name = "death@" + spot.getBlockX() + "," + spot.getBlockY() + "," + spot.getBlockZ();
        String note = cause == null || cause.isBlank() ? "died here" : cause;
        remember(new Landmark(name, Landmark.Kind.DEATH, world, spot.getX(), spot.getY(), spot.getZ(), note, "game",
            clock.getAsLong()));
        recordFailure("survive", "moving through " + world, "death", "recover drops or make camp before going back");
    }

    public synchronized void rememberPlayerBase(String playerName, Location at) {
        if (at.getWorld() == null) {
            return;
        }
        remember(new Landmark(playerName + "'s base", Landmark.Kind.BASE, at.getWorld().getName(), at.getX(),
            at.getY(), at.getZ(), "", "survey", clock.getAsLong()));
    }

    public synchronized void recordFailure(String actionKey, String situation, String causeClass, String lesson) {
        long now = clock.getAsLong();
        String action = trimKey(actionKey);
        String sit = trimKey(situation);
        String cause = trimKey(causeClass);
        db.update("""
            INSERT INTO failure_index(action_key, situation, cause_class, lesson, count, last_at)
            VALUES(?, ?, ?, ?, 1, ?)
            ON CONFLICT(action_key, situation, cause_class) DO UPDATE SET
              count=count+1, lesson=CASE WHEN excluded.lesson != '' THEN excluded.lesson ELSE lesson END,
              last_at=excluded.last_at
            """, action, sit, cause, lesson == null ? "" : lesson, now);
    }

    public synchronized void setLesson(String actionKey, String situation, String causeClass, String lesson) {
        recordFailure(actionKey, situation, causeClass, lesson);
        db.update("""
            UPDATE failure_index SET lesson=? WHERE action_key=? AND situation=? AND cause_class=?
            """, lesson, trimKey(actionKey), trimKey(situation), trimKey(causeClass));
    }

    public synchronized List<FailureEntry> relevantFailures(String actionKey, String situation) {
        String action = trimKey(actionKey);
        String sit = trimKey(situation);
        List<FailureEntry> rows = db.query("""
            SELECT action_key, situation, cause_class, lesson, count, last_at FROM failure_index
            WHERE count > 0 AND (action_key=? OR situation=?)
            ORDER BY last_at DESC LIMIT 20
            """, Notebook::readFailure, action, sit);
        return rows.stream().limit(MAX_FAILURES_SHOWN).toList();
    }

    public synchronized void pin(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        db.insert("INSERT INTO pinned_notes(text, pinned_at) VALUES(?, ?)", text.trim(), clock.getAsLong());
        List<Long> ids = db.query("SELECT id FROM pinned_notes ORDER BY pinned_at DESC", row -> row.getLong("id"));
        for (int i = MAX_PINNED; i < ids.size(); i++) {
            db.update("DELETE FROM pinned_notes WHERE id=?", ids.get(i));
        }
    }

    public synchronized void unpinOldest() {
        db.update("DELETE FROM pinned_notes WHERE id=(SELECT id FROM pinned_notes ORDER BY pinned_at ASC LIMIT 1)");
    }

    public synchronized List<Landmark> landmarks(Pos from, String world) {
        return db.query("SELECT name, kind, world, x, y, z, note, source, updated_at FROM landmarks",
            Notebook::readLandmark).stream()
            .sorted(Comparator
                .comparingInt((Landmark landmark) -> landmark.blocksAway(from, world) < 0 ? 999_999
                    : landmark.blocksAway(from, world))
                .thenComparing(Landmark::name))
            .limit(MAX_LANDMARKS_STORED)
            .toList();
    }

    /** Text block for model briefings: places, lessons, chapters, pins. */
    public synchronized String briefingSection(Mission mission, Pos feet, String world, String upcomingAction) {
        StringBuilder text = new StringBuilder();
        List<Landmark> places = landmarks(feet, world).stream().limit(MAX_LANDMARKS_SHOWN).toList();
        if (!places.isEmpty()) {
            text.append("Places remembered:\n");
            places.forEach(landmark -> text.append("  ").append(landmark.line(feet, world)).append('\n'));
        }
        List<FailureEntry> failures = relevantFailures(upcomingAction, world);
        if (!failures.isEmpty()) {
            text.append("Past failures to heed:\n");
            failures.forEach(entry -> text.append("  ").append(entry.line()).append('\n'));
        }
        List<String> pins = db.query("SELECT text FROM pinned_notes ORDER BY pinned_at DESC LIMIT ?",
            row -> row.getString("text"), MAX_PINNED);
        if (!pins.isEmpty()) {
            text.append("Pinned notes:\n");
            pins.reversed().forEach(note -> text.append("  ").append(note).append('\n'));
        }
        if (mission != null) {
            text.append(foldedMissionLog(mission));
        }
        return text.isEmpty() ? "" : text.toString();
    }

    /** Collapses older mission turns into chapter summaries; keeps recent lines raw. */
    public synchronized String foldedMissionLog(Mission mission) {
        maybeWriteChapter(mission);
        List<String> chapters = db.query("""
            SELECT summary FROM memory_chapters WHERE mission_id=? ORDER BY from_turn
            """, row -> row.getString("summary"), mission.id());
        StringBuilder text = new StringBuilder();
        if (!chapters.isEmpty()) {
            text.append("Earlier chapters:\n");
            for (int i = 0; i < chapters.size(); i++) {
                text.append("  Ch").append(i + 1).append(": ").append(chapters.get(i)).append('\n');
            }
        }
        List<Mission.Line> calls = mission.log().stream().filter(Mission.Line::isCall).toList();
        int keepFrom = Math.max(0, calls.size() - LOG_LINES_KEPT_RAW);
        if (keepFrom < calls.size()) {
            text.append("Recent calls:\n");
            for (int i = keepFrom; i < calls.size(); i++) {
                text.append("  ").append(calls.get(i).describe()).append('\n');
            }
        }
        return text.toString();
    }

    private void maybeWriteChapter(Mission mission) {
        List<Mission.Line> calls = mission.log().stream().filter(Mission.Line::isCall).toList();
        int lastChapterEnd = db.query("""
            SELECT COALESCE(MAX(to_turn), 0) FROM memory_chapters WHERE mission_id=?
            """, row -> row.getInt(1), mission.id()).stream().findFirst().orElse(0);
        int newCalls = calls.size() - lastChapterEnd;
        if (newCalls < LOG_LINES_BEFORE_CHAPTER) {
            return;
        }
        int toTurn = lastChapterEnd + LOG_LINES_BEFORE_CHAPTER;
        List<Mission.Line> slice = calls.subList(lastChapterEnd, toTurn);
        String summary = summarize(slice);
        db.insert("""
            INSERT INTO memory_chapters(mission_id, summary, from_turn, to_turn, created_at)
            VALUES(?, ?, ?, ?, ?)
            """, mission.id(), summary, lastChapterEnd + 1, toTurn, clock.getAsLong());
    }

    static String summarize(List<Mission.Line> calls) {
        int ok = 0;
        int failed = 0;
        List<String> notes = new ArrayList<>();
        for (Mission.Line line : calls) {
            if (line.failed()) {
                failed++;
                if (line.receipt() != null) {
                    String seen = line.receipt().observed();
                    if (seen.length() > 80) {
                        seen = seen.substring(0, 77) + "...";
                    }
                    notes.add(line.tool() + ": " + seen);
                } else {
                    notes.add(line.tool() + " failed");
                }
            } else if (line.receipt() != null) {
                ok++;
            }
        }
        String detail = notes.isEmpty() ? "" : " Notable: " + String.join("; ", notes.stream().limit(4).toList());
        return calls.size() + " decisions (" + ok + " ok, " + failed + " failed)." + detail;
    }

    private static String structureName(String type) {
        return type.toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    private void trimLandmarks() {
        List<Long> ids = db.query("SELECT id FROM landmarks ORDER BY updated_at ASC", row -> row.getLong("id"));
        for (int i = MAX_LANDMARKS_STORED; i < ids.size(); i++) {
            db.update("DELETE FROM landmarks WHERE id=?", ids.get(i));
        }
    }

    private static String trimKey(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim().toLowerCase(Locale.ROOT);
        return trimmed.length() > 120 ? trimmed.substring(0, 117) + "..." : trimmed;
    }

    private static Landmark readLandmark(ResultSet row) throws SQLException {
        return new Landmark(row.getString("name"), Landmark.Kind.parse(row.getString("kind")), row.getString("world"),
            row.getDouble("x"), row.getDouble("y"), row.getDouble("z"), row.getString("note"),
            row.getString("source"), row.getLong("updated_at"));
    }

    private static FailureEntry readFailure(ResultSet row) throws SQLException {
        return new FailureEntry(row.getString("action_key"), row.getString("situation"),
            row.getString("cause_class"), row.getString("lesson"), row.getInt("count"), row.getLong("last_at"));
    }

    /** Merges a new mark with an existing landmark of the same name or within a few blocks. */
    public synchronized Optional<Landmark> findNear(String world, String name, Pos at) {
        return db.query("""
            SELECT name, kind, world, x, y, z, note, source, updated_at FROM landmarks WHERE world=?
            """, Notebook::readLandmark, world).stream()
            .filter(landmark -> landmark.name().equalsIgnoreCase(name)
                || landmark.at().distanceSquared(at) <= MERGE_BLOCKS * MERGE_BLOCKS)
            .findFirst();
    }
}