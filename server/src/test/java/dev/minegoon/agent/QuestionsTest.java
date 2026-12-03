package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dev.minegoon.agent.Questions.Asked;
import dev.minegoon.agent.Questions.Question;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class QuestionsTest {

    private static final UUID ALEX = UUID.randomUUID();
    private static final UUID STEVE = UUID.randomUUID();
    private static final List<Question> WOOD = List.of(
        new Question("Where?", List.of("at the base", "away from the base")),
        new Question("Which kind?", List.of("any", "oak", "spruce")));

    private final List<Asked> shown = new ArrayList<>();
    private final Questions questions = new Questions((player, asked) -> shown.add(asked));

    @Test
    void typingAnswersAtOnce() {
        CompletableFuture<String> answer = questions.ask(ALEX, WOOD);
        assertTrue(questions.waiting(ALEX));
        questions.typed(ALEX, "whatever is closest");
        assertEquals("whatever is closest", answer.join());
        assertFalse(questions.waiting(ALEX));
    }

    @Test
    void picksAnswerOnceEveryQuestionHasOne() {
        CompletableFuture<String> answer = questions.ask(ALEX, WOOD);
        shown.getFirst().pick(1, 2);
        assertFalse(answer.isDone());
        shown.getFirst().pick(0, 0);
        assertEquals("Where? at the base; Which kind? spruce", answer.join());
        assertFalse(questions.waiting(ALEX));
    }

    @Test
    void typingAfterSomePicksKeepsThem() {
        CompletableFuture<String> answer = questions.ask(ALEX, WOOD);
        shown.getFirst().pick(0, 1);
        questions.typed(ALEX, "birch please");
        assertEquals("Where? away from the base; and said: birch please", answer.join());
    }

    @Test
    void aNewSetReplacesTheOldAndOldClicksDoNothing() {
        CompletableFuture<String> first = questions.ask(ALEX, WOOD);
        CompletableFuture<String> second = questions.ask(ALEX, WOOD.subList(0, 1));
        assertTrue(first.isCancelled());
        shown.getFirst().pick(0, 0);
        shown.getFirst().pick(1, 0);
        assertFalse(second.isDone());
        shown.getLast().pick(0, 1);
        assertEquals("Where? away from the base", second.join());
    }

    @Test
    void anotherPlayerCannotAnswer() {
        CompletableFuture<String> answer = questions.ask(ALEX, WOOD);
        assertFalse(questions.waiting(STEVE));
        assertFalse(questions.waiting(null));
        questions.typed(STEVE, "oak");
        assertFalse(answer.isDone());
    }

    @Test
    void cancellingClosesTheSet() {
        CompletableFuture<String> answer = questions.ask(ALEX, WOOD);
        answer.cancel(false);
        assertFalse(questions.waiting(ALEX));
    }

    @Test
    void readsAndChecksArguments() {
        List<Question> read = Questions.read(new Args(JsonParser.parseString("""
            {"questions": [{"question": "Which kind?", "options": ["any", " oak ", ""]}]}""").getAsJsonObject()));
        assertEquals(List.of(new Question("Which kind?", List.of("any", "oak"))), read);
        assertThrows(Args.Refused.class, () -> Questions.read(new Args(JsonParser.parseString("""
            {"questions": [{"question": "Which kind?", "options": ["any"]}]}""").getAsJsonObject())));
        assertThrows(Args.Refused.class, () -> Questions.read(new Args(JsonParser.parseString("""
            {"questions": []}""").getAsJsonObject())));
    }
}
