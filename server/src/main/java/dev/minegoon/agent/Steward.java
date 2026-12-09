package dev.minegoon.agent;

import com.google.gson.JsonArray;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.actions.Receipt;
import dev.minegoon.jobs.Gate;
import dev.minegoon.jobs.JobBoard;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Task;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import dev.minegoon.trips.Lender;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * The model behind the foreman's gate. Each rule that fires is a few cheap
 * turns: the model reads what came up and the options, may look, ask the
 * player and read the answer, or, for gear, borrow from the player or take
 * from their chest with their yes, and ends by choosing one option. When the
 * model cannot be reached or never chooses, the rule does what it does alone.
 */
public final class Steward implements Gate {

    static final String CHOOSE = "choose";
    static final String ASK = "ask_player";
    static final Duration ASK_WAIT = Duration.ofSeconds(30);
    static final int MAX_TURNS = 6;

    private static final String SYSTEM = """
        You decide for %s, a helper player in Minecraft Java 26.4 survival, what to do about one thing that came
        up while it works for a player. The briefing says what came up and the options; the first is what the
        helper would do on its own. Each turn call one tool. End with choose and one option's id: nothing happens
        until you do. Keep to the first option unless the situation, the player's words, or what you found make
        another better. Ask the player only when the answer could change your pick, in one short question; they
        have %d seconds to answer.
        Gear is weapons, tools, armor, shields and buckets. For gear, call player_gear first. The player keeps the
        best of each kind; ask only for a spare they carry, or for one they likely keep in a chest. Name the item,
        and say they can drop it or tell you which chest. When they drop it, wait_for_drop. When they say it is in
        a chest, find_chests where they said, look_in_chest, and take_from_chest only what they agreed to. Never
        take anything without their yes. Choose got_it only once you hold it; otherwise pick another option.
        choose's say is the one line said in chat about your pick; leave it empty for the option's own line.
        """;

    /** One proposal being decided: the calls made so far, whether the player answered, and the pick once made. */
    public static final class Decision {

        private final Proposal proposal;
        private final List<String> log = new ArrayList<>();
        private boolean answered;
        private Choice chosen;

        Decision(Proposal proposal) {
            this.proposal = proposal;
        }

        public Proposal proposal() {
            return proposal;
        }

        /** The player answered a question asked in this decision, so taking what they agreed to is allowed. */
        public boolean answered() {
            return answered;
        }
    }

    private final ModelClient model;
    private final String deskModel;
    private final MissionBoard missions;
    private final JobBoard board;
    private final Inbox inbox;
    private final Reactions reactions;
    private final Function<String, Optional<UUID>> online;
    private final Toolbox<Decision> toolbox;
    private final Set<String> always = new HashSet<>(Set.of(CHOOSE, ASK));
    private final ModelFires fires;
    private final Logger log;
    private final Supplier<String> helperName;

    /**
     * {@code looks} are tools that only look, offered for every decision;
     * {@code gear} only when a proposal is about gear. {@code online} finds a
     * player in the helper's world by name.
     */
    public Steward(ModelClient model, String deskModel, MissionBoard missions, JobBoard board, Inbox inbox,
                   Reactions reactions, Function<String, Optional<UUID>> online, List<Tool<Decision>> looks, List<Tool<Decision>> gear,
                   Supplier<String> state, ModelFires fires, Logger log, Supplier<String> helperName) {
        this.model = model;
        this.deskModel = deskModel;
        this.missions = missions;
        this.board = board;
        this.inbox = inbox;
        this.reactions = reactions;
        this.online = online;
        List<Tool<Decision>> all = new ArrayList<>(List.of(choose(), ask()));
        all.addAll(looks);
        all.addAll(gear);
        looks.forEach(look -> always.add(look.name()));
        this.toolbox = new Toolbox<>(all, state);
        this.fires = fires;
        this.log = log;
        this.helperName = helperName;
    }

    @Override
    public Choice decide(Proposal proposal) {
        if (!model.enabled()) {
            return AUTO.decide(proposal);
        }
        Decision decision = new Decision(proposal);
        String system = SYSTEM.formatted(helperName.get(), ASK_WAIT.toSeconds());
        JsonArray offered = proposal.gear().isEmpty() ? toolbox.specs(always) : toolbox.specs();
        for (int turn = 1; turn <= MAX_TURNS && decision.chosen == null; turn++) {
            ToolCall call;
            try {
                call = model.pick(deskModel, system, briefing(decision, turn), offered);
            } catch (IOException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new Cancelled();
                }
                log.warning("Could not reach the model for a decision: " + e.getMessage());
                break;
            }
            fires.fired(false, "steward", deskModel, call.usage(), call.name());
            board.countModelCall(proposal.task().id());
            Receipt receipt = toolbox.run(call, decision);
            decision.log.add(call.name() + " " + call.arguments() + " -> "
                + (receipt.confirmed() ? "" : "refused: ") + receipt.observed());
        }
        return decision.chosen == null ? AUTO.decide(proposal) : decision.chosen;
    }

    String briefing(Decision decision, int turn) {
        Proposal proposal = decision.proposal;
        Task task = proposal.task();
        StringBuilder text = new StringBuilder();
        text.append("Working for ").append(task.ownerName()).append(" on ").append(task.describe()).append(".\n");
        Optional.ofNullable(task.missionId()).flatMap(missions::mission)
            .ifPresent(mission -> text.append("Their request: ").append(mission.describe()).append(".\n"));
        text.append("What came up: ").append(proposal.situation()).append('\n');
        text.append("Options:\n").append(proposal.options().stream()
            .map(option -> "- " + option.id() + ": " + option.label()).collect(Collectors.joining("\n"))).append('\n');
        if (!proposal.gear().isEmpty()) {
            text.append("Gear this is about: ").append(proposal.gear().stream().map(Lender.Kind::key)
                .collect(Collectors.joining(", "))).append(".\n");
        }
        if (!decision.log.isEmpty()) {
            text.append("So far:\n").append(String.join("\n", decision.log)).append('\n');
        }
        text.append("Now ").append(toolbox.state()).append(".\n");
        text.append("Turn ").append(turn).append(" of ").append(MAX_TURNS).append('.');
        return text.toString();
    }

    private Tool<Decision> choose() {
        return Tool.of(CHOOSE, "Picks one of the options, which the helper then does. Ends the decision.", """
            {"type": "object", "properties": {
              "option": {"type": "string", "description": "The id of one option in the briefing"},
              "say": {"type": "string", "description": "One line said in chat about it; empty for the option's own"}
            }, "required": ["option"]}""", (args, decision) -> {
                String id = args.text("option");
                if (decision.proposal.options().stream().noneMatch(option -> option.id().equals(id))) {
                    throw new Args.Refused("there is no option " + id + "; pick one of "
                        + decision.proposal.options().stream().map(Option::id).collect(Collectors.joining(", ")));
                }
                String say = args.text("say", "");
                decision.chosen = new Choice(id, say.isBlank() ? null : say);
                return Receipt.confirmed(CHOOSE, "Chose " + id + ".");
            });
    }

    private Tool<Decision> ask() {
        return Tool.of(ASK, "Says one question to the player in chat and waits up to "
            + ASK_WAIT.toSeconds() + " seconds for the answer.", """
            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}""",
            (args, decision) -> {
                String question = args.text("text");
                UUID player = online.apply(decision.proposal.task().ownerName())
                    .orElseThrow(() -> new Args.Refused("the player is not in this world to ask"));
                Optional<String> answer = inbox.ask(player, question, ASK_WAIT);
                decision.answered |= answer.isPresent();
                return Receipt.confirmed(ASK, answer.map(said -> {
                    String reacted = reactions.answered(question, decision.proposal.task().ownerName(), said);
                    return "They said: " + said + (reacted.isEmpty() ? "" : "\nYou said back: " + reacted);
                }).orElse("No answer in " + ASK_WAIT.toSeconds() + " seconds."));
            });
    }
}
