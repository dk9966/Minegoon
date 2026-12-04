package dev.minegoon.agent;

import dev.minegoon.actions.Receipt;
import dev.minegoon.agent.Conversation.Line;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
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
 * mission. Before the turn thinks, the line gets a quick {@link Reactions
 * reaction}: always when it names the helper, answers its question, or
 * follows up on what the helper just said to that player, and otherwise when
 * the fast model judges it was said to the helper. When what is wanted is unclear it asks, as questions the player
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
        Where to take it from matters most. The helper never breaks or hunts anything in a player's base on its
        own: their builds and the ground about 12 blocks around them, such as the trees in the yard, the fields
        and the pens. So wood, stone, sand, crops, meat and the like come from beyond the base. Asked for more
        than a handful (about 8) of such things, with nothing said about where: get at once, with a question
        saying where it will look, such as "Getting it past your base. Anywhere in particular?" with "Nearest
        woods past the base" first.
        Which form or kind, such as logs or planks, or which wood: never worth a question. Take the raw form,
        which crafts into the rest, of the kind they named or any kind, and say so.
        A briefing with their answer: act on the request with it. A place: start_mission with the place. From
        inside their base after all: command allow, with a radius that covers it. If it changes a get already
        under way: start_mission, with the request restated in full. If it changes nothing: answer briefly.
        A briefing with what you have just said: carry on from it without saying it again. When it was reply
        enough, such as to thanks: ignore.
        """;


    private final ModelClient model;
    private final String deskModel;
    private final Toolbox<Heard> toolbox;
    /** Every tool but ask, for when asking is used up. */
    private final List<String> decide;
    private final MissionBoard missions;
    private final Supplier<List<String>> status;
    private final Supplier<String> state;
    private final Questions questions;
    private final Conversation conversation;
    private final Reactions reactions;
    private final Results results;
    private final ModelFires fires;
    private final Consumer<String> say;
    private final Logger log;
    private final Supplier<List<String>> names;

    /**
     * {@code tools} are built around this desk's {@link Asker}. {@code status} is what the helper is working on;
     * {@code state} is where it is and how it is doing. {@code names} are every name it answers to, its current
     * one first.
     */
    public FrontDesk(ModelClient model, String deskModel, Function<Asker, List<Tool<Heard>>> tools,
                     MissionBoard missions, Supplier<List<String>> status, Supplier<String> state, Questions questions,
                     Conversation conversation, Reactions reactions, Results results, ModelFires fires, Consumer<String> say, Logger log,
                     Supplier<List<String>> names) {
        this.model = model;
        this.deskModel = deskModel;
        List<Tool<Heard>> all = tools.apply(this::ask);
        this.toolbox = new Toolbox<>(all, () -> "");
        this.decide = all.stream().map(Tool::name).filter(name -> !name.equals(ASK)).toList();
        this.missions = missions;
        this.status = status;
        this.state = state;
        this.questions = questions;
        this.conversation = conversation;
        this.reactions = reactions;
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
        turn(new Heard(speaker, text, 0), conversation.heard(speaker.name(), text), text, "");
    }

    /** {@code said} is what the speaker said just now: the request, or the answer to a question. */
    private void turn(Heard heard, List<Line> before, String said, String answers) {
        Optional<Mission> mission = missions.current();
        List<String> called = names.get();
        boolean sure = heard.rounds() > 0 || mentions(called, said) || followsUp(before, heard.speaker().name());
        String reacted = reactions.react(Stream.concat(before.stream(),
            Stream.of(new Line(heard.speaker().name(), said, false))).toList(), sure);
        String briefing = briefing(heard, before, mission) + answers
            + (reacted.isEmpty() ? "" : "You have just said: " + reacted + '\n');
        ToolCall call;
        try {
            call = model.pick(deskModel, SYSTEM.formatted(called.getFirst(), nicknames(called), MOST_ROUNDS),
                briefing, heard.mayAsk() ? toolbox.specs() : toolbox.specs(decide));
        } catch (IOException e) {
            log.warning("Could not read chat with the model: " + e.getMessage());
            // Every line comes here, so only a line that names the helper is owed an apology.
            String sorry = mentions(called, heard.text()) ? "Sorry, I didn't catch that. Try get 5 diamond." : "";
            if (!sorry.isEmpty()) {
                say.accept(sorry);
            }
            results.desk(new Results.Desk(null, "{}", false, sorry, 0));
            return;
        }
        Receipt receipt = toolbox.run(call, heard);
        fires.fired(false, "desk", deskModel, call.usage(), call.name());
        missions.event(mission.map(Mission::id).orElse(null), "small desk: " + call.name() + " " + call.arguments()
            + " -> " + (receipt.confirmed() ? "ok" : "failed") + ", %d+%d tokens, cost %.5f".formatted(
                call.usage().promptTokens(), call.usage().completionTokens(), call.usage().cost()));
        String reply = receipt.confirmed() ? receipt.observed() : "Sorry, I can't: " + receipt.observed();
        if (!reply.isBlank()) {
            say.accept(reply);
        }
        results.desk(new Results.Desk(call.name(), call.arguments().toString(), receipt.confirmed(), reply,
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
                    List<Line> before = conversation.heard(speaker.name(), answer);
                    // A click completes the answer on the server thread, and a turn blocks on the model.
                    Thread.ofVirtual().start(() -> turn(new Heard(speaker, heard.text(), heard.rounds() + 1), before,
                        answer, Questions.describe(asked, answer) + '\n'));
                } else if (failure instanceof TimeoutException && !started) {
                    say.accept("Never mind, " + speaker.name() + ". Tell me again when you're ready.");
                }
            });
    }

    /** The helper's other names and the words players use for any helper, without repeats. */
    static String nicknames(List<String> called) {
        return Stream.concat(called.stream().skip(1), NICKNAMES.stream()).distinct().collect(Collectors.joining(", "));
    }

    /** The helper spoke last, and the player before it, if any, was {@code speaker}. */
    private static boolean followsUp(List<Line> before, String speaker) {
        int last = before.size() - 1;
        if (last < 0 || !before.get(last).helper()) {
            return false;
        }
        while (last >= 0 && before.get(last).helper()) {
            last--;
        }
        return last < 0 || before.get(last).speaker().equals(speaker);
    }

    private static boolean mentions(List<String> called, String text) {
        String any = Stream.concat(called.stream(), NICKNAMES.stream()).map(Pattern::quote)
            .collect(Collectors.joining("|"));
        return Pattern.compile("\\b(" + any + ")\\b", Pattern.CASE_INSENSITIVE).matcher(text).find();
    }

    private String briefing(Heard heard, List<Line> before, Optional<Mission> mission) {
        StringBuilder briefing = new StringBuilder();
        if (!before.isEmpty()) {
            briefing.append("Chat before:\n").append(before.stream().map(Line::toString)
                .collect(Collectors.joining("\n"))).append('\n');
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
