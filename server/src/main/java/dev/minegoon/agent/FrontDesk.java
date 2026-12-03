package dev.minegoon.agent;

import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads every chat line with one cheap model turn, briefed with the chat just
 * before it: ignores a line meant for someone else, asks when it cannot tell,
 * and otherwise answers it, acts on it at once, or starts or changes a
 * mission. When what is wanted is unclear it asks, at most twice per request,
 * and the answer is briefed with the request it answers. A line during a
 * mission is briefed with the mission's plan and its latest lines. A ! line
 * and the plain brakes (stop, pause, resume, come) never come here.
 */
public final class FrontDesk {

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
        A missing detail: go with the likeliest meaning and say what you assumed. Ask only when the answer
        changes what you would do, one short question at a time, at most %d per request.
        Which item is meant is unclear, such as "oak wood" (logs, bark blocks, or planks): ask, and start nothing.
        A big get, such as a stack or more or something found far away, with nothing said about where to look or
        where to bring it: get at once, with a question saying what you assumed. A small get: just get.
        A line answering your question: act on the request with it. If it changes a get already under way:
        start_mission, with the request restated in full. If it changes nothing: answer briefly.
        """;

    private final ModelClient model;
    private final String deskModel;
    private final Toolbox<Speaker> toolbox;
    /** Every tool but ask, for when the questions are used up. */
    private final List<String> decide;
    private final MissionBoard missions;
    private final Foreman foreman;
    private final Results results;
    private final ModelFires fires;
    private final Consumer<String> say;
    private final Logger log;
    private final Supplier<List<String>> names;
    private final Asking asking;
    private final Deque<String> chat = new ArrayDeque<>();

    /** names are every name the helper answers to, its current one first. */
    public FrontDesk(ModelClient model, String deskModel, List<Tool<Speaker>> tools, MissionBoard missions,
                     Foreman foreman, Results results, ModelFires fires, Consumer<String> say, Logger log,
                     Supplier<List<String>> names, Asking asking) {
        this.model = model;
        this.deskModel = deskModel;
        this.toolbox = new Toolbox<>(tools, () -> "");
        this.decide = tools.stream().map(Tool::name).filter(name -> !name.equals("ask")).toList();
        this.missions = missions;
        this.foreman = foreman;
        this.results = results;
        this.fires = fires;
        this.say = say;
        this.log = log;
        this.names = names;
        this.asking = asking;
    }

    public boolean enabled() {
        return model.enabled();
    }

    /** Not on the server thread: the model call blocks. */
    public void hear(Speaker speaker, String text) {
        Optional<Mission> mission = missions.current();
        List<String> before = remember(speaker.name() + ": " + text);
        Optional<Asking.Open> open = asking.hear(speaker.id(), text, System.currentTimeMillis());
        boolean mayAsk = open.map(asked -> asked.questions().size() < Asking.MOST).orElse(true);
        List<String> called = names.get();
        ToolCall call;
        fires.calling(false, "desk", deskModel);
        try {
            call = model.pick(deskModel, SYSTEM.formatted(called.getFirst(), nicknames(called), Asking.MOST),
                briefing(speaker, text, before, mission, open), mayAsk ? toolbox.specs() : toolbox.specs(decide));
        } catch (IOException e) {
            log.warning("Could not read chat with the model: " + e.getMessage());
            // Every line comes here, so only a line that names the helper is owed an apology.
            String said = mentions(called, text) ? "Sorry, I didn't catch that. Try get 5 diamond." : "";
            if (!said.isEmpty()) {
                reply(said);
            }
            results.desk(new Results.Desk(null, "{}", false, said, 0));
            asking.settle(speaker.id());
            return;
        }
        Receipt receipt = toolbox.run(call, speaker);
        asking.settle(speaker.id());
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

    private String briefing(Speaker speaker, String text, List<String> before, Optional<Mission> mission,
                            Optional<Asking.Open> open) {
        StringBuilder briefing = new StringBuilder();
        if (!before.isEmpty()) {
            briefing.append("Chat before:\n").append(String.join("\n", before)).append('\n');
        }
        open.ifPresent(asked -> briefing.append(speaker.name()).append(" asked for: ").append(asked.request())
            .append("\nYou asked: ").append(String.join(" / ", asked.questions()))
            .append("\nThe line below is their answer, unless it is plainly about something else. ")
            .append(asked.questions().size() < Asking.MOST ? "You may ask once more." : "No more questions: decide.")
            .append('\n'));
        briefing.append(speaker.name()).append(" said: ").append(text).append('\n');
        briefing.append(String.join("\n", foreman.status())).append('\n');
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
