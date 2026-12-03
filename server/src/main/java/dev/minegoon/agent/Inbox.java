package dev.minegoon.agent;

import dev.minegoon.MainThread.Cancelled;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The one question the helper has open to a player. While it waits, that
 * player's next chat line is the answer instead of a new request. Commands and
 * the plain brakes still reach the helper first.
 */
public final class Inbox {

    private record Question(UUID to, CompletableFuture<String> answer) {
    }

    private final Consumer<String> say;
    private final AtomicReference<Question> open = new AtomicReference<>();

    public Inbox(Consumer<String> say) {
        this.say = say;
    }

    /** Says the question and waits for the player's answer. Empty when none comes in time. Worker thread. */
    public Optional<String> ask(UUID player, String question, Duration wait) {
        Question asked = new Question(player, new CompletableFuture<>());
        open.set(asked);
        say.accept(question);
        try {
            return Optional.of(asked.answer().get(wait.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException silent) {
            return Optional.empty();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new Cancelled();
        } catch (ExecutionException impossible) {
            throw new IllegalStateException(impossible);
        } finally {
            open.compareAndSet(asked, null);
        }
    }

    /** Takes a chat line as the answer when a question to that player is open. True when it did. Any thread. */
    public boolean hear(UUID player, String text) {
        Question asked = open.get();
        return asked != null && asked.to().equals(player) && open.compareAndSet(asked, null)
            && asked.answer().complete(text);
    }
}
