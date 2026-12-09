package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import dev.minegoon.Database;
import dev.minegoon.actions.Receipt;
import dev.minegoon.agent.FrontDesk.Heard;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrontDeskTest {

    private static final Speaker STEVE = new Speaker(UUID.randomUUID(), "Steve", null);
    private static final String WOOD = """
        {"questions": [
          {"question": "Where?", "options": ["at the base", "away from the base"]},
          {"question": "Which kind?", "options": ["any", "oak", "spruce"]}]}""";

    @TempDir
    Path folder;

    private Database db;
    private final BlockingQueue<String> said = new LinkedBlockingQueue<>();

    @BeforeEach
    void open() throws SQLException {
        db = new Database(folder.resolve("minegoon.db"));
    }

    @AfterEach
    void close() throws SQLException {
        db.close();
    }

    @Test
    void anAnswerBringsATurnBriefedWithTheRequest() throws InterruptedException {
        Questions questions = new Questions((player, asked) -> Thread.ofVirtual().start(() -> {
            asked.pick(1, 2);
            asked.pick(0, 0);
        }));
        ScriptedModel model = new ScriptedModel()
            .then("ask", WOOD)
            .then("answer", "{\"text\": \"Spruce from the base, then.\"}");
        desk(model, questions).hear(STEVE, "Builder, get wood");

        assertEquals("Spruce from the base, then.", said.poll(5, TimeUnit.SECONDS));
        awaitTurns(2);
        assertTrue(model.briefings.get(0).startsWith("Steve said: Builder, get wood\n"), model.briefings.get(0));
        String briefing = model.briefings.get(1);
        assertTrue(briefing.contains("Steve asked for: Builder, get wood\n"), briefing);
        assertTrue(briefing.endsWith("You asked: 1. Where? (at the base / away from the base) "
            + "2. Which kind? (any / oak / spruce)\nThey answered: Where? at the base; Which kind? spruce\n"), briefing);
        assertTrue(said.isEmpty());
    }

    @Test
    void asksAtMostTwicePerRequest() throws InterruptedException {
        Questions questions = new Questions((player, asked) -> Thread.ofVirtual().start(() -> {
            for (int i = 0; i < asked.questions().size(); i++) {
                asked.pick(i, 0);
            }
        }));
        ScriptedModel model = new ScriptedModel()
            .then("ask", WOOD)
            .then("ask", WOOD)
            .then("answer", "{\"text\": \"Oak from the base.\"}");
        desk(model, questions).hear(STEVE, "Builder, get wood");

        assertEquals("Oak from the base.", said.poll(5, TimeUnit.SECONDS));
        awaitTurns(3);
        assertTrue(names(model.offered.get(0)).contains("ask"));
        assertTrue(names(model.offered.get(1)).contains("ask"));
        assertFalse(names(model.offered.get(2)).contains("ask"));
    }

    @Test
    void theConsoleIsNeverAsked() throws InterruptedException {
        ScriptedModel model = new ScriptedModel().then("answer", "{\"text\": \"Hi.\"}");
        desk(model, new Questions((player, asked) -> { })).hear(new Speaker(null, "CONSOLE", null), "hello");

        assertEquals("Hi.", said.poll(5, TimeUnit.SECONDS));
        assertFalse(names(model.offered.getFirst()).contains("ask"));
    }

    @Test
    void theHelperStateIsInTheBriefing() throws InterruptedException {
        ScriptedModel model = new ScriptedModel().then("answer", "{\"text\": \"Here.\"}");
        desk(model, new Questions((player, asked) -> { })).hear(STEVE, "where are you");

        assertEquals("Here.", said.poll(5, TimeUnit.SECONDS));
        assertTrue(model.briefings.getFirst().contains("The helper is at 0 64 0 in plains.\n"),
            model.briefings.getFirst());
    }

    @Test
    void aLineNamingTheHelperIsMetWithAReactionFirst() throws InterruptedException {
        ScriptedModel model = new ScriptedModel()
            .saying("Hey Steve!")
            .then("answer", "{\"text\": \"Gathering oak for you.\"}");
        desk(model, new Questions((player, asked) -> { })).hear(STEVE, "hey builder, what's up");

        assertEquals("Hey Steve!", said.poll(5, TimeUnit.SECONDS));
        assertEquals("Gathering oak for you.", said.poll(5, TimeUnit.SECONDS));
        assertEquals("Steve: hey builder, what's up", model.heard.getFirst());
        assertTrue(model.briefings.getFirst().endsWith("You have just said: Hey Steve!\n"), model.briefings.getFirst());
    }

    @Test
    void anAnswerIsMetWithAReactionToo() throws InterruptedException {
        Questions questions = new Questions((player, asked) -> Thread.ofVirtual().start(() -> {
            asked.pick(0, 1);
            asked.pick(1, 2);
        }));
        ScriptedModel model = new ScriptedModel()
            .saying("Oak wood? Sure.")
            .saying("Spruce, gotcha.")
            .then("ask", WOOD)
            .then("answer", "{\"text\": \"Heading out for spruce.\"}");
        desk(model, questions).hear(STEVE, "Builder, get wood");

        assertEquals("Oak wood? Sure.", said.poll(5, TimeUnit.SECONDS));
        assertEquals("Spruce, gotcha.", said.poll(5, TimeUnit.SECONDS));
        assertEquals("Heading out for spruce.", said.poll(5, TimeUnit.SECONDS));
        awaitTurns(2);
        assertTrue(model.heard.get(1).endsWith("\nSteve: Where? away from the base; Which kind? spruce"),
            model.heard.get(1));
    }

    @Test
    void aLineRightAfterTheHelperSpokeIsMetWithAReaction() throws InterruptedException {
        ScriptedModel model = new ScriptedModel()
            .saying("Wood? Sure.")
            .saying("Torches too, got it.")
            .then("answer", "{\"text\": \"On it.\"}")
            .then("answer", "{\"text\": \"Adding torches.\"}");
        FrontDesk desk = desk(model, new Questions((player, asked) -> { }));
        desk.hear(STEVE, "Builder, get wood");
        desk.hear(STEVE, "and some torches too");

        assertEquals(List.of("Wood? Sure.", "On it.", "Torches too, got it.", "Adding torches."),
            List.of(said.take(), said.take(), said.take(), said.take()));
        assertEquals("Steve: Builder, get wood\nYou: Wood? Sure.\nYou: On it.\nSteve: and some torches too",
            model.heard.get(1));
        assertFalse(model.systems.get(1).contains("write only"), model.systems.get(1));
    }

    @Test
    void theFastModelJudgesALineThatMayBeForSomeoneElse() throws InterruptedException {
        ScriptedModel model = new ScriptedModel()
            .saying("-")
            .then("ignore", "{}");
        desk(model, new Questions((player, asked) -> { })).hear(STEVE, "wanna go mining?");

        assertTrue(model.systems.getFirst().contains("write only: -"), model.systems.getFirst());
        assertFalse(model.briefings.getFirst().contains("You have just said"), model.briefings.getFirst());
        assertTrue(said.isEmpty());
    }

    /** A turn an answer brings runs on its own thread and records itself just after it speaks. */
    private void awaitTurns(int count) throws InterruptedException {
        Path results = folder.resolve("results.jsonl");
        for (int waited = 0; waited < 500 && turns(results) < count; waited++) {
            Thread.sleep(10);
        }
    }

    private static long turns(Path results) {
        try {
            return Files.exists(results) ? Files.readAllLines(results).stream()
                .filter(line -> line.startsWith("{\"desk\"")).count() : 0;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private FrontDesk desk(ScriptedModel model, Questions questions) {
        Tool<Heard> answer = Tool.of("answer", "says something", """
            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}""",
            (args, heard) -> Receipt.confirmed("answer", args.text("text")));
        Tool<Heard> ignore = Tool.of("ignore", "says nothing", (args, heard) -> Receipt.confirmed("ignore", ""));
        Conversation conversation = new Conversation();
        Consumer<String> say = line -> {
            conversation.said("Builder", line);
            said.add(line);
        };
        Logger log = Logger.getAnonymousLogger();
        return new FrontDesk(model, "cheap", asker -> List.of(answer, ignore, DeskTools.ask(asker)),
            new MissionBoard(db, mission -> { }), () -> List.of("Idle."), () -> "at 0 64 0 in plains", questions,
            conversation, new Reactions(model, "quick", () -> List.of("Builder"), ModelFires.NONE, say, log),
            new Results(folder.resolve("results.jsonl")), ModelFires.NONE, say, log, () -> List.of("Builder"));
    }

    private static List<String> names(JsonArray specs) {
        List<String> names = new ArrayList<>();
        specs.forEach(spec -> names.add(spec.getAsJsonObject().getAsJsonObject("function").get("name").getAsString()));
        return names;
    }
}
