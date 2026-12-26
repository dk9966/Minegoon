package dev.minegoon.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.Database;
import dev.minegoon.jobs.Mission;
import dev.minegoon.world.Pos;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NotebookTest {

    @TempDir
    Path folder;

    private Database db;
    private AtomicLong clock;
    private Notebook notebook;

    @BeforeEach
    void open() throws SQLException {
        db = new Database(folder.resolve("minegoon.db"));
        clock = new AtomicLong(1_000L);
        notebook = new Notebook(db, clock::get);
    }

    @AfterEach
    void close() throws SQLException {
        db.close();
    }

    @Test
    void landmarksAndFailuresSurviveRestart() throws SQLException {
        notebook.remember(new Landmark("camp", Landmark.Kind.CAMP, "world", 10, 64, -5, "bed chest", "agent",
            clock.get()));
        notebook.recordFailure("get_items iron", "iron trip", "stuck", "try a ravine");
        db.close();

        Database again = new Database(folder.resolve("minegoon.db"));
        Notebook reloaded = new Notebook(again, clock::get);
        List<Landmark> places = reloaded.landmarks(new Pos(0, 64, 0), "world");
        assertEquals(1, places.size());
        assertEquals("camp", places.getFirst().name());
        assertTrue(reloaded.relevantFailures("get_items iron", "iron trip").getFirst().lesson().contains("ravine"));
        again.close();
    }

    @Test
    void foldsLongMissionLogsIntoChapters() {
        List<Mission.Line> calls = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            calls.add(Mission.Line.call("get_items", new com.google.gson.JsonObject()));
        }
        Mission mission = new Mission(1, null, "Steve", "get iron", dev.minegoon.jobs.Task.Status.ACTIVE, null,
            "world", 0, 64, 0, null, calls, 0, 0, 0, 0, clock.get());
        String folded = notebook.foldedMissionLog(mission);
        assertTrue(folded.contains("Earlier chapters:"), folded);
        assertTrue(folded.contains("Recent calls:"), folded);
    }

    @Test
    void summarizeCountsOutcomes() {
        var args = new com.google.gson.JsonObject();
        Mission.Line ok = new Mission.Line("get_items", args, null,
            dev.minegoon.actions.Receipt.confirmed("get_items", "done"), null);
        Mission.Line bad = new Mission.Line("come_to", args, null,
            dev.minegoon.actions.Receipt.refused("come_to", "no path"), null);
        String text = Notebook.summarize(List.of(ok, bad, bad));
        assertTrue(text.contains("2 failed"));
        assertTrue(text.contains("1 ok"));
    }
}