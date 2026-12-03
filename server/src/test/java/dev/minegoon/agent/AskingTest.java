package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AskingTest {

    private static final UUID ALEX = UUID.randomUUID();
    private static final long MINUTE = 60_000L;

    @Test
    void anAnswerIsBriefedWithTheRequestItAnswers() {
        Asking asking = new Asking();
        assertEquals(Optional.empty(), asking.hear(ALEX, "get 64 oak wood", 0));
        assertTrue(asking.ask(ALEX, "Logs, bark blocks, or planks?"));
        asking.settle(ALEX);
        assertTrue(asking.awaits(ALEX, MINUTE));
        assertEquals(Optional.of(new Asking.Open("get 64 oak wood", List.of("Logs, bark blocks, or planks?"))),
            asking.hear(ALEX, "logs", MINUTE));
    }

    @Test
    void asksAtMostTwicePerRequest() {
        Asking asking = new Asking();
        asking.hear(ALEX, "get 64 oak wood", 0);
        assertTrue(asking.ask(ALEX, "Logs or planks?"));
        asking.settle(ALEX);
        asking.hear(ALEX, "the brown ones", 1);
        assertTrue(asking.ask(ALEX, "Oak logs, then?"));
        asking.settle(ALEX);
        asking.hear(ALEX, "whatever", 2);
        assertFalse(asking.ask(ALEX, "Are you sure?"));
    }

    @Test
    void aTurnThatAsksNothingClosesTheRequest() {
        Asking asking = new Asking();
        asking.hear(ALEX, "get 64 oak wood", 0);
        asking.ask(ALEX, "Logs or planks?");
        asking.settle(ALEX);
        asking.hear(ALEX, "logs", 1);
        asking.settle(ALEX);
        assertFalse(asking.awaits(ALEX, 2));
        assertEquals(Optional.empty(), asking.hear(ALEX, "get 3 torches", 2));
    }

    @Test
    void anUnansweredQuestionLapsesAfterTwoMinutes() {
        Asking asking = new Asking();
        asking.hear(ALEX, "get 64 oak wood", 0);
        asking.ask(ALEX, "Logs or planks?");
        asking.settle(ALEX);
        assertFalse(asking.awaits(ALEX, 2 * MINUTE));
        assertEquals(Optional.empty(), asking.hear(ALEX, "get 3 torches", 2 * MINUTE));
    }

    @Test
    void theConsoleCanBeAskedToo() {
        Asking asking = new Asking();
        asking.hear(null, "get 64 oak wood", 0);
        assertTrue(asking.ask(null, "Logs or planks?"));
        asking.settle(null);
        assertTrue(asking.awaits(null, 1));
    }
}
