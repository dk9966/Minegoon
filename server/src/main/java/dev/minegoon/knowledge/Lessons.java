package dev.minegoon.knowledge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the model learned on top of knowledge.yml, one lesson per thing, kept
 * across restarts. A newer lesson about a thing replaces the older one, and
 * once the file is full the oldest lesson makes room.
 */
public final class Lessons {

    static final int CAP = 64;

    /** Moves to try first, and where, for one thing, with a note in the model's words. */
    public record Lesson(List<Way> ways, List<String> biomes, List<String> visit, String note) {
        public Lesson {
            ways = ways == null ? List.of() : List.copyOf(ways);
            biomes = biomes == null ? List.of() : List.copyOf(biomes);
            visit = visit == null ? List.of() : List.copyOf(visit);
            note = note == null ? "" : note;
        }

        boolean empty() {
            return ways.isEmpty() && biomes.isEmpty() && visit.isEmpty() && note.isBlank();
        }

        Find asFind() {
            return new Find(ways, Integer.MIN_VALUE, Integer.MAX_VALUE, null, biomes, visit, null);
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Map<String, Lesson> lessons = new LinkedHashMap<>();

    public Lessons(Path file) {
        this.file = file;
        if (Files.isRegularFile(file)) {
            try {
                Map<String, Lesson> saved = GSON.fromJson(Files.readString(file),
                    new TypeToken<Map<String, Lesson>>() { }.getType());
                if (saved != null) {
                    saved.forEach((name, lesson) -> lessons.put(name,
                        new Lesson(lesson.ways(), lesson.biomes(), lesson.visit(), lesson.note())));
                }
            } catch (IOException | RuntimeException e) {
                throw new IllegalStateException("Could not read " + file + ": " + e.getMessage(), e);
            }
        }
    }

    public synchronized Optional<Lesson> get(String name) {
        return Optional.ofNullable(lessons.get(name));
    }

    /** The lesson's moves and places go first, then what the knowledge file says. */
    public synchronized Find apply(String name, Find base) {
        Lesson lesson = lessons.get(name);
        return lesson == null ? base : lesson.asFind().then(base);
    }

    /** Saves a lesson in place of any older one about the same thing. False when it says nothing. */
    public synchronized boolean learn(String name, Lesson lesson) {
        if (lesson.empty()) {
            return false;
        }
        lessons.remove(name);
        if (lessons.size() >= CAP) {
            lessons.remove(lessons.keySet().iterator().next());
        }
        lessons.put(name, lesson);
        save();
        return true;
    }

    public synchronized int size() {
        return lessons.size();
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(lessons));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
