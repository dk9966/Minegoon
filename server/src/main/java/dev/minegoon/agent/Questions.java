package dev.minegoon.agent;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Questions the helper put to one player, waiting for the answer: an option
 * picked for every question, or whatever the player types first. A player has
 * at most one set open, and a new set takes the place of the old one. The front
 * desk and a mission both ask through here.
 */
public final class Questions {

    /** How long a set stays open before the asker goes on without an answer. */
    public static final Duration WAIT = Duration.ofMinutes(3);
    public static final int MAX_QUESTIONS = 3;
    public static final int MIN_OPTIONS = 2;
    public static final int MAX_OPTIONS = 4;

    /** The schema of one question, for a tool that asks one. */
    static final String QUESTION = """
        {"type": "object", "properties": {
          "question": {"type": "string", "description": "Short and plain, such as: Where should I get it?"},
          "options": {"type": "array", "minItems": %d, "maxItems": %d, "items": {"type": "string"},
                      "description": "A few words each, the likeliest first"}
        }, "required": ["question", "options"]}""".formatted(MIN_OPTIONS, MAX_OPTIONS);
    /** The schema of a set of questions, for a tool that asks. */
    static final String SCHEMA = """
        {"type": "object", "properties": {"questions": {"type": "array", "minItems": 1, "maxItems": %d,
          "items": %s}}, "required": ["questions"]}""".formatted(MAX_QUESTIONS, QUESTION);

    public record Question(String text, List<String> options) {

        public Question {
            options = List.copyOf(options);
        }
    }

    /** One open set. Clicks hold on to it, so a click on an old set changes nothing. */
    public static final class Asked {

        private final List<Question> questions;
        private final String[] picks;
        private final CompletableFuture<String> answer = new CompletableFuture<>();

        private Asked(List<Question> questions) {
            this.questions = List.copyOf(questions);
            this.picks = new String[questions.size()];
        }

        public List<Question> questions() {
            return questions;
        }

        /** Picks an option. The set is answered once every question has one. */
        public synchronized void pick(int question, int option) {
            if (answer.isDone()) {
                return;
            }
            picks[question] = questions.get(question).options().get(option);
            if (IntStream.range(0, picks.length).allMatch(i -> picks[i] != null)) {
                answer.complete(picked());
            }
        }

        private synchronized void type(String text) {
            String picked = picked();
            answer.complete(picked.isEmpty() ? text : picked + "; and said: " + text);
        }

        private String picked() {
            return IntStream.range(0, picks.length).filter(i -> picks[i] != null)
                .mapToObj(i -> questions.get(i).text() + " " + picks[i]).collect(Collectors.joining("; "));
        }
    }

    private final Map<UUID, Asked> open = new ConcurrentHashMap<>();
    private final BiConsumer<UUID, Asked> show;

    /** {@code show} puts a set in front of the player. */
    public Questions(BiConsumer<UUID, Asked> show) {
        this.show = show;
    }

    /** Cancelling the answer, or letting it time out, closes the set. */
    public CompletableFuture<String> ask(UUID player, List<Question> questions) {
        Asked asked = new Asked(questions);
        Asked old = open.put(player, asked);
        if (old != null) {
            old.answer.cancel(false);
        }
        asked.answer.whenComplete((answer, failure) -> open.remove(player, asked));
        show.accept(player, asked);
        return asked.answer;
    }

    public boolean waiting(UUID player) {
        return player != null && open.containsKey(player);
    }

    /** What the player typed answers their open set. */
    public void typed(UUID player, String text) {
        Asked asked = open.get(player);
        if (asked != null) {
            asked.type(text);
        }
    }

    /** The questions from a tool's arguments. */
    static List<Question> read(Args args) {
        List<Question> questions = args.objects("questions").stream().map(Questions::question).toList();
        if (questions.isEmpty() || questions.size() > MAX_QUESTIONS) {
            throw new Args.Refused("ask 1 to " + MAX_QUESTIONS + " questions");
        }
        return questions;
    }

    /** One question, in the {@link #QUESTION} shape. */
    static Question question(Args question) {
        List<String> options = question.texts("options").stream().filter(option -> !option.isEmpty()).toList();
        if (options.size() < MIN_OPTIONS || options.size() > MAX_OPTIONS) {
            throw new Args.Refused("each question needs " + MIN_OPTIONS + " to " + MAX_OPTIONS + " options");
        }
        return new Question(question.text("question"), options);
    }

    /** The questions and the answer, as a line for a model to read. */
    static String describe(List<Question> questions, String answer) {
        return "You asked: " + list(questions) + "\nThey answered: " + answer;
    }

    /** The questions, numbered, each with its options. */
    static String list(List<Question> questions) {
        return IntStream.range(0, questions.size())
            .mapToObj(i -> (i + 1) + ". " + questions.get(i).text() + " (" + String.join(" / ",
                questions.get(i).options()) + ")").collect(Collectors.joining(" "));
    }
}
