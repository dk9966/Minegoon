package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.Database;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MissionDeathCountTest {

    @Test
    void missionDeathsPersistAndRecord(@TempDir Path dir) throws SQLException {
        Database db = new Database(dir.resolve("test.db"));
        List<Mission> ended = new ArrayList<>();
        MissionBoard board = new MissionBoard(db, ended::add);
        long id = db.insert("""
            INSERT INTO missions (owner, owner_name, request, status, world, home_x, home_y, home_z, created_at)
            VALUES (NULL, 'Steve', 'return', 'ACTIVE', 'world', 0, 64, 0, ?)
            """, System.currentTimeMillis());
        board.countDeath(id);
        board.countDeath(id);
        Mission mission = board.mission(id).orElseThrow();
        assertEquals(2, mission.deaths());
        Results results = new Results(dir.resolve("results.jsonl"));
        results.record(mission);
        board.setStatus(id, Task.Status.DONE, "done");
        assertEquals(2, ended.getLast().deaths());
    }
}