package dev.minegoon.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.knowledge.Lessons.Lesson;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LessonsTest {

    @TempDir
    Path folder;

    @Test
    void aNewerLessonReplacesTheOlderOne() {
        Lessons lessons = new Lessons(folder.resolve("lessons.json"));
        lessons.learn("cow", advice("look in plains"));
        lessons.learn("cow", advice("look in meadows"));
        assertEquals(1, lessons.size());
        assertEquals("look in meadows", lessons.get("cow").orElseThrow().note());
    }

    @Test
    void lessonsSurviveARestart() {
        Path file = folder.resolve("lessons.json");
        new Lessons(file).learn("cow", advice("look in plains"));
        Lesson saved = new Lessons(file).get("cow").orElseThrow();
        assertEquals(List.of(Way.ROAM), saved.ways());
        assertEquals("look in plains", saved.note());
    }

    @Test
    void theLessonGoesBeforeTheKnowledge() {
        Lessons lessons = new Lessons(folder.resolve("lessons.json"));
        lessons.learn("cow", advice("look in plains"));
        Find base = new Find(List.of(Way.CAVE), 0, 10, 5, List.of("desert"), List.of(), null);
        Find applied = lessons.apply("cow", base);
        assertEquals(List.of(Way.ROAM, Way.CAVE), applied.ways());
        assertEquals(List.of("plains", "desert"), applied.biomes());
        assertEquals(5, applied.best());
    }

    @Test
    void aFullFileDropsTheOldestLesson() {
        Lessons lessons = new Lessons(folder.resolve("lessons.json"));
        for (int i = 0; i < Lessons.CAP; i++) {
            lessons.learn("thing" + i, advice("maybe"));
        }
        lessons.learn("new", advice("newest"));
        assertEquals(Lessons.CAP, lessons.size());
        assertTrue(lessons.get("thing0").isEmpty());
        assertTrue(lessons.get("new").isPresent());
    }

    @Test
    void aLessonThatSaysNothingIsRefused() {
        Lessons lessons = new Lessons(folder.resolve("lessons.json"));
        assertFalse(lessons.learn("cow", new Lesson(List.of(), List.of(), List.of(), " ")));
        assertEquals(0, lessons.size());
    }

    private static Lesson advice(String note) {
        return new Lesson(List.of(Way.ROAM), List.of("plains"), List.of(), note);
    }
}
