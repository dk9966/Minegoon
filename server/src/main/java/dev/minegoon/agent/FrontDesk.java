package dev.minegoon.agent;

import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.Line;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads every chat line with one cheap model turn, briefed with the chat just
 * before it: ignores a line meant for someone else, asks when it cannot tell,
 * and otherwise answers it, acts on it at once, or starts or changes a
 * mission. A line that names the helper, or answers its question, first gets
 * a quick reaction from a fast model, so the player hears back while the turn
 * is still thinking. When what is wanted is unclear it asks, as questions the player
 * clicks or types an answer to, at most twice per request, and the answer
 * brings another turn briefed with the request it answers. A line during a
 * mission is briefed with the mission's plan and its latest lines. A ! line
 * and the plain brakes (stop, pause, resume, come) never come here.
 */
public final class FrontDesk {

    /** A line the desk is reading, and how many times its speaker has been asked about it. */
    public record Heard(Speaker speaker, String text, int rounds) {

        /** Only a player can be asked, and only {@link #MOST_ROUNDS} times, so the desk never asks in circles. */
        boolean mayAsk() {
            return speaker.id() != null && rounds < MOST_ROUNDS;
        }
    }

    /** Puts questions about the line being read to its speaker; the answer comes back as another turn. */
    public interface Asker {
        /** started: the work began anyway, so no answer is fine and nothing more is said. */
        void ask(Heard heard, List<Questions.Question> questions, boolean started);
    }

    static final String ASK = "ask";
    static final int MOST_ROUNDS = 2;
    private static final int RECENT_LINES = 3;
    private static final int RECENT_CHAT = 8;
    private static final List<String> NICKNAMES = List.of("goon", "minegoon", "bot", "helper");

    private static final String SYSTEM = """
        You read every Minecraft chat line near %s, a helper player in Minecraft Java 26.3 survival, and pick one
        tool. Players may call it by its name, part of it, or a nickname such as %s.
        First decide whether the line is meant for the helper, using the chat before it. A line that names the
        helper, follows up on the helper's own words, or asks a helper for something is meant for it. Players
        talking to each other or about something else: ignore. When you cannot tell: answer with a short question,
        such as "Were you talking to me?".
        Questions and greetings: answer, from what the briefing says. What it is carrying: inventory. What is
        around: look_around. How the work is going: status. What is affecting it, such as poison or regeneration: effects.
        A request for some of one item and nothing more: get ("a few" is 3, "some" is 8, "a stack" is 64).
        Asking for what it already holds, such as "give me your carrots" or "hand over 5 torches": give.
        Anything else the helper must do, such as several items, a way or place to search, strip mining, or
        coming back after: start_mission, with the request restated in full.
        While a mission runs, a message that adds to it or changes it: amend_mission. Dropping it: command stop.
        A new name for the helper, such as "call yourself Steve": rename.
        Something survival cannot give, such as bedrock or a command block: answer, and say why.
        A missing detail: go with the likeliest meaning and say what you assumed. Ask only when a wrong guess
        would cost the player something, and the chat, briefing, inventory or look_around cannot settle it, at
        most %d times per request, with the fewest questions that settle it and the likeliest option first.
        Where to take it from matters most. Wood, stone, sand, dirt, crops, wool, meat and the like come out of
        the world, and the nearest may be the speaker's base: their trees, walls, fields and animals. Asked for
        more than a handful (about 8) of such things, with nothing said about where: ask where, and start
        nothing, such as "Where should I get it?" with "Away from here, in the wild", "Right around here".
        Which form or kind, such as logs or planks, or which wood: never worth a question. Take the raw form,
        which crafts into the rest, of the kind they named or any kind, and say so.
        A briefing with their answer: act on the request with it. Away from here, or not from their base:
        start_mission with keep_clear, the request restated with where. A place: start_mission with the place.
        Right around here: get. If it changes a get already under way: start_mission, with the request restated
        in full. If it changes nothing: answer briefly.
        A briefing with what you have just said: carry on from it without saying it again. When it was reply
        enough, such as to thanks: ignore.
        """;

    private static final String REACT = """
        You are %s, a helper player in a Minecraft survival game, chatting in game. Someone just spoke to you,
        and you will work out a proper answer in a moment. For now, react at once the way a friend would on hearing
        it: a few casual words that show you heard and what it is about, such as "Oak wood? Sure." or "Hey Steve!"
        or "Hmm, let me look." Never answer it, never say what you have, will do, or how, and never ask anything:
        that comes next. Under 8 words, no emojis.
        """;

    private final ModelClient model;
    private final String deskModel;
    private final String reactModel;
    private final Toolbox<Heard> toolbox;
    /** Every tool but ask, for when asking is used up. */
    private final List<String> decide;
    private final MissionBoard missions;
    private final Supplier<List<String>> status;
    private final Supplier<String> state;
    private final Questions questions;
    private final Results results;
    private final ModelFires fires;
    private final Consumer<String> say;
    private final Logger log;
    private final Supplier<List<String>> names;
    private final Deque<String> chat = new ArrayDeque<>();

    /**
     * {@code reactModel} says the quick reaction, or nothing when blank. {@code tools} are built around this desk's
     * {@link Asker}. {@code status} is what the helper is working on;
     * {@code state} is where it is and how it is doing. {@code names} are every name it answers to, its current
     * one first.
     */
    public FrontDesk(ModelClient model, String deskModel, String reactModel, Function<Asker, List<Tool<Heard>>> tools,
                     MissionBoard missions, Supplier<List<String>> status, Supplier<String> state, Questions questions,
                     Results results, ModelFires fires, Consumer<String> say, Logger log,
                     Supplier<List<String>> names) {
        this.model = model;
        this.deskModel = deskModel;
        this.reactModel = reactModel;
        List<Tool<Heard>> all = tools.apply(this::ask);
        this.toolbox = new Toolbox<>(all, () -> "");
        this.decide = all.stream().map(Tool::name).filter(name -> !name.equals(ASK)).toList();
        this.missions = missions;
        this.status = status;
        this.state = state;
        this.questions = questions;
        this.results = results;
        this.fires = fires;
        this.say = say;
        this.log = log;
        this.names = names;
    }

    public boolean enabled() {
        return model.enabled();
    }

    /** Not on the server thread: the model call blocks. */
    public void hear(Speaker speaker, String text) {
        String line = speaker.name() + ": " + text;
        turn(new Heard(speaker, text, 0), remember(line), line, "");
    }

    /** {@code line} is the newest chat line, the one this turn reads: the request, or the answer to a question. */
    private void turn(Heard heard, List<String> before, String line, String answers) {
        Optional<Mission> mission = missions.current();
        List<String> called = names.get();
        boolean toHelper = heard.rounds() > 0 || mentions(called, heard.text());
        String reacted = toHelper ? react(called.getFirst(), before, line) : "";
        String briefing = briefing(heard, before, mission) + answers
            + (reacted.isEmpty() ? "" : "You have just said: " + reacted + '\n');
        ToolCall call;
        try {
            call = model.pick(deskModel, SYSTEM.formatted(called.getFirst(), nicknames(called), MOST_ROUNDS),
                briefing, heard.mayAsk() ? toolbox.specs() : toolbox.specs(decide));
        } catch (IOException e) {
            log.warning("Could not read chat with the model: " + e.getMessage());
            // Every line comes here, so only a line that names the helper is owed an apology.
            String said = mentions(called, heard.text()) ? "Sorry, I didn't catch that. Try get 5 diamond." : "";
            if (!said.isEmpty()) {
                reply(said);
            }
            results.desk(new Results.Desk(null, "{}", false, said, 0));
            return;
        }
        Receipt receipt = toolbox.run(call, heard);
        fires.fired(false, "desk", deskModel, call.usage(), call.name());
        missions.event(mission.map(Mission::id).orElse(null), "small desk: " + call.name() + " " + call.arguments()
            + " -> " + (receipt.confirmed() ? "ok" : "failed") + ", %d+%d tokens, cost %.5f".formatted(
                call.usage().promptTokens(), call.usage().completionTokens(), call.usage().cost()));
        String said = receipt.confirmed() ? receipt.observed() : "Sorry, I can't: " + receipt.observed();
        if (!said.isBlank()) {
            reply(said);
        }
        results.desk(new Results.Desk(call.name(), call.arguments().toString(), receipt.confirmed(), said,
            call.usage().cost()));
    }

    private void ask(Heard heard, List<Questions.Question> asked, boolean started) {
        if (!heard.mayAsk()) {
            if (started) {
                return;
            }
            throw new Args.Refused("no more questions; act on the request with the likeliest meaning");
        }
        Speaker speaker = heard.speaker();
        questions.ask(speaker.id(), asked)
            .orTimeout(Questions.WAIT.toMillis(), TimeUnit.MILLISECONDS)
            .whenComplete((answer, failure) -> {
                if (answer != null) {
                    String line = speaker.name() + ": " + answer;
                    List<String> before = remember(line);
                    // A click completes the answer on the server thread, and a turn blocks on the model.
                    Thread.ofVirtual().start(() -> turn(new Heard(speaker, heard.text(), heard.rounds() + 1), before,
                        line, Questions.describe(asked, answer) + '\n'));
                } else if (failure instanceof TimeoutException && !started) {
                    reply("Never mind, " + speaker.name() + ". Tell me again when you're ready.");
                }
            });
    }

    /** Says and returns a few words that show the line was heard, or nothing when the fast model cannot. */
    private String react(String name, List<String> before, String line) {
        if (reactModel.isBlank()) {
            return "";
        }
        Line reaction;
        try {
            reaction = model.line(reactModel, REACT.formatted(name),
                String.join("\n", Stream.concat(before.stream(), Stream.of(line)).toList()));
        } catch (IOException e) {
            log.warning("Could not react to chat: " + e.getMessage());
            return "";
        }
        fires.fired(false, "react", reactModel, reaction.usage(), "line");
        if (!reaction.text().isEmpty()) {
            reply(reaction.text());
        }
        return reaction.text();
    }

    private void reply(String said) {
        say.accept(said);
        remember(names.get().getFirst() + ": " + said);
    }

    /** Adds a line to the recent chat and returns the lines that came before it. Lines arrive on many threads. */
    private synchronized List<String> remember(String line) {
        List<String> before = List.copyOf(chat);
        chat.addLast(line);
        if (chat.size() > RECENT_CHAT) {
            chat.removeFirst();
        }
        return before;
    }

    /** The helper's other names and the words players use for any helper, without repeats. */
    private static String nicknames(List<String> called) {
        return Stream.concat(called.stream().skip(1), NICKNAMES.stream()).distinct().collect(Collectors.joining(", "));
    }

    private static boolean mentions(List<String> called, String text) {
        String any = Stream.concat(called.stream(), NICKNAMES.stream()).map(Pattern::quote)
            .collect(Collectors.joining("|"));
        return Pattern.compile("\\b(" + any + ")\\b", Pattern.CASE_INSENSITIVE).matcher(text).find();
    }

    private String briefing(Heard heard, List<String> before, Optional<Mission> mission) {
        StringBuilder briefing = new StringBuilder();
        if (!before.isEmpty()) {
            briefing.append("Chat before:\n").append(String.join("\n", before)).append('\n');
        }
        briefing.append(heard.speaker().name()).append(heard.rounds() == 0 ? " said: " : " asked for: ")
            .append(heard.text()).append('\n');
        briefing.append(String.join("\n", status.get())).append('\n');
        briefing.append("The helper is ").append(state.get()).append(".\n");
        mission.ifPresent(running -> {
            if (running.plan() != null) {
                briefing.append("Its plan: ").append(String.join("; ", running.plan().steps())).append('\n');
            }
            List<Mission.Line> log = running.log();
            if (!log.isEmpty()) {
                briefing.append("Latest:\n").append(log.subList(Math.max(0, log.size() - RECENT_LINES), log.size())
                    .stream().map(Mission.Line::describe).collect(Collectors.joining("\n"))).append('\n');
            }
        });
        return briefing.toString();
    }
}
