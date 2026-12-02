package dev.minegoon.agent;

import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Reads one sentence aimed at the helper, such as "Builder, what are you
 * carrying?", with one cheap model turn: answers it, acts on it at once, starts
 * or changes a mission, or asks the player what the sentence leaves out. An
 * answer brings a second turn that has to act. A sentence during a mission is
 * briefed with the mission's plan and its latest lines. A ! line and the plain
 * brakes (stop, pause, resume, come) never come here.
 */
public final class FrontDesk {

    /** A sentence the desk is reading, and whether the speaker has already answered questions about it. */
    public record Heard(Speaker speaker, String text, boolean answered) {
    }

    static final String ASK = "ask";
    private static final int RECENT_LINES = 3;

    private static final String SYSTEM = """
        You read Minecraft chat aimed at %s, a helper player in Minecraft Java 26.3 survival, and pick one tool.
        Questions and greetings: answer, from what the briefing says. What it is carrying: inventory. What is
        around: look_around. How the work is going: status.
        A request for some of one item and nothing more: get ("a few" is 3, "some" is 8, "a stack" is 64).
        Anything else the helper must do, such as several items, a way or place to search, strip mining, or
        coming back after: start_mission, with the request restated in full.
        While a mission runs, a message that adds to it or changes it: amend_mission. Dropping it: command stop.
        Something survival cannot give, such as bedrock or a command block: answer, and say why.
        A request that leaves out something that changes the work, such as which kind, how many, where to look,
        or what to do after, when the briefing cannot settle it: ask, with the fewest questions that settle it
        and the likeliest option first. Never ask what inventory or look_around can tell, and never about a
        request that says it all, such as "get 5 oak_log". Once they have answered, act on the request with
        their answers.
        """;

    private final ModelClient model;
    private final String deskModel;
    private final Toolbox<Heard> toolbox;
    private final Set<String> afterAnswer;
    private final MissionBoard missions;
    private final Supplier<List<String>> status;
    private final Supplier<String> state;
    private final Questions questions;
    private final Results results;
    private final ModelFires fires;
    private final Consumer<String> say;
    private final Logger log;
    private final String helperName;

    /** {@code status} is what the helper is working on; {@code state} is where it is and how it is doing. */
    public FrontDesk(ModelClient model, String deskModel, List<Tool<Heard>> tools, MissionBoard missions,
                     Supplier<List<String>> status, Supplier<String> state, Questions questions, Results results,
                     ModelFires fires, Consumer<String> say, Logger log, String helperName) {
        this.model = model;
        this.deskModel = deskModel;
        List<Tool<Heard>> all = new ArrayList<>(tools);
        all.add(ask());
        this.toolbox = new Toolbox<>(all, () -> "");
        this.afterAnswer = tools.stream().map(Tool::name).collect(Collectors.toUnmodifiableSet());
        this.missions = missions;
        this.status = status;
        this.state = state;
        this.questions = questions;
        this.results = results;
        this.fires = fires;
        this.say = say;
        this.log = log;
        this.helperName = helperName;
    }

    public boolean enabled() {
        return model.enabled();
    }

    /** Not on the server thread: the model call blocks. */
    public void hear(Speaker speaker, String text) {
        turn(new Heard(speaker, text, false), "");
    }

    private void turn(Heard heard, String answers) {
        Optional<Mission> mission = missions.current();
        ToolCall call;
        fires.calling(false, "desk", deskModel);
        try {
            call = model.pick(deskModel, SYSTEM.formatted(helperName), briefing(heard, mission) + answers,
                mayAsk(heard) ? toolbox.specs() : toolbox.specs(afterAnswer));
        } catch (IOException e) {
            log.warning("Could not read chat with the model: " + e.getMessage());
            String said = "Sorry, I didn't catch that. Try get 5 diamond.";
            say.accept(said);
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
            say.accept(said);
        }
        results.desk(new Results.Desk(call.name(), call.arguments().toString(), receipt.confirmed(), said,
            call.usage().cost()));
    }

    /** Only a player can be asked, and only once per sentence, so the desk never asks in circles. */
    private static boolean mayAsk(Heard heard) {
        return heard.speaker().id() != null && !heard.answered();
    }

    private Tool<Heard> ask() {
        return Tool.of(ASK, """
            Asks the speaker what the request leaves out before anything is done, as questions with a few \
            options each. Their answer comes back to you with the request.""", Questions.SCHEMA, (args, heard) -> {
                if (!mayAsk(heard)) {
                    throw new Args.Refused("act on the request now, without asking");
                }
                List<Questions.Question> asked = Questions.read(args);
                questions.ask(heard.speaker().id(), asked)
                    .orTimeout(Questions.WAIT.toMillis(), TimeUnit.MILLISECONDS)
                    .whenComplete((answer, failure) -> {
                        if (answer != null) {
                            Thread.ofVirtual().start(() -> turn(new Heard(heard.speaker(), heard.text(), true),
                                Questions.describe(asked, answer) + '\n'));
                        } else if (failure instanceof TimeoutException) {
                            say.accept("Never mind, " + heard.speaker().name() + ". Tell me again when you're ready.");
                        }
                    });
                return Receipt.confirmed(ASK, "");
            });
    }

    private String briefing(Heard heard, Optional<Mission> mission) {
        StringBuilder briefing = new StringBuilder();
        briefing.append(heard.speaker().name()).append(" said: ").append(heard.text()).append('\n');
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
