package dev.minegoon.agent;

import com.google.gson.JsonArray;
import dev.minegoon.ItemSet;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.Settings;
import dev.minegoon.actions.Receipt;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.jobs.Mission.Line;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import dev.minegoon.trips.Guard;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Works a mission through on the worker thread, one tool call per turn. The
 * model decides every step: each tool does one thing and stops with the
 * reason when it cannot go on, and nothing chooses the next step but the
 * model. Each turn the model gets a fresh, short briefing: the request, the
 * plan, the latest calls with their receipts, and the helper's state now.
 * There is no chat history to reread, so a late turn costs what an early one
 * does, and a mission carries on after a restart from what is saved. While
 * the model thinks, the helper stands guard: it fights off what attacks and
 * heals.
 *
 * The planner model writes the plan and takes every turn after something went
 * wrong or changed. The cheap model takes the turns where things go to plan.
 */
public final class MissionRunner {

    static final String WRITE_PLAN = "write_plan";
    static final String FINISH = "finish";
    static final String GIVE_UP = "give_up";
    /** Before there is a plan: writing one, giving up, and the calls that only look. */
    private static final Set<String> PLANNING = Set.of(WRITE_PLAN, GIVE_UP, "plan_preview", "look_around", "inventory");
    private static final int MODEL_TRIES = 3;
    private static final int NEAR_BY_DEFAULT = 4;
    private static final int MAX_NEAR = 64;
    /** The same call failing this many times in a row means the model is not reading its receipts. */
    private static final int SAME_FAILURES = 3;
    /** Log lines in the briefing. Older ones are left out, so a long mission stays cheap to brief. */
    private static final int RECENT_LINES = 40;

    private static final String SYSTEM = """
        You control %s, a helper player in Minecraft Java 26.3 survival, to carry out one player's request.
        You decide every step. Each turn you call exactly one tool; the helper does that one thing and you read
        a receipt: what the game shows happened. Receipts are the truth, not what was hoped.
        First write the plan with write_plan. A plan is not the goal said again: it gets the helper from where
        it stands now, with what it holds now, to the goal. Before writing it, call plan_preview for what the
        player wants (for a set of armor or tools, the shared material is enough) to see every step from the
        current inventory, where each raw material is found, the explore moves that suit it, and what to carry
        for a dangerous trip; use inventory or look_around if you need more. For a request that is not about
        getting items, such as sorting chests, working a device or building, survey and read its guide instead.
        Then write stages in order, each with:
        - aim: what the stage achieves, such as "a stone pickaxe and a sword" or "24 diamonds";
        - get: every item the stage gathers, crafts, smelts or hunts, with counts, including tools, fuel, food,
          torches and blocks the later stages need, not only the end product;
        - where: where the helper goes and how it finds that place: biome, height (y), a forest, a cliff, a
          cave mouth or ravine, mountains, a structure, back to the player;
        - do: the tool calls, in order;
        - watch_for: what can go wrong in that place and what to do about it.
        Then if_then: what the helper does when things change along the way, at least for night, hunger, low
        health, a tool wearing out, a full inventory, creepers, skeletons and crowds of monsters, endermen
        (never look at them), lava and water underground, no way down found, getting lost, and dying.
        Last, done_when: checks the game can test once the whole request is done (the helper has N of an item,
        or is within R blocks of a player). Choose checks that all hold at the end, after anything is handed
        over. Players read the plan in chat, so write it in plain words.
        How the tools work:
        - mine, hunt, farm and fill work only on what is in sight, and stop with the reason when they cannot
          go on. explore makes one move to a better place to look; follow it with the tool that gets the
          thing. When nothing suitable is in sight, explore with a move plan_preview lists for that thing, and
          with new_ground when those keep failing. When a move has nowhere to go, pick another.
        - make crafts and smelts from what is held, the crafting table and furnace included. When it says what
          to get first, get that.
        - Counts are how many more to get, not totals.
        - For everything else, such as sorting storage, working furnaces, doors and levers, building,
          reading or wiring redstone, and looking after animals: survey shows what is around as things,
          with each one's place and labels, creatures included; guide says how that kind of job is done;
          then go_to, open, put, take, use_block, place_block and break_block do it one block at a time.
          scan gives the exact blocks of a box and watch shows how they change tick by tick. build makes a
          blueprint or a layout in the scan format; blueprints lists the known ones and save_blueprint
          keeps a build. use_creature clicks creatures with an item, and trade deals with villagers.
          Places are x y z as survey and scan give them. What a thing is for is yours to judge from its
          labels and contents.
        - Monsters that attack are fought or run from on the spot, and low health is healed by waiting and
          eating, also while you think; a receipt says what the helper did on its own meanwhile. Everything
          else is yours to decide.
        - A long tool call stops after %d minutes, or as soon as the player adds to the request, and says
          what it got so far. Read the note, then carry on or change course.
        Rules of thumb:
        - Eat when food is 14 or less and the helper holds food. With no food, hunt or harvest some before
          going on.
        - When a receipt says a tool is about to break, make another before going on, or pass wear_out to use
          it up when another cannot be made yet. A better pickaxe or sword is worth making when what is held
          makes it without a trip.
        - Night under the open sky without armor: sleep if the helper holds a bed, otherwise dig_in, unless the
          next work is underground, where night makes no difference.
        - Before a deep trip, carry what plan_preview lists for it: food, blocks, a sword or axe, torches.
        - A full inventory: drop what the plan does not need, such as dirt, gravel and extra cobblestone.
        - After a death, call recover_items with the place in the note straight away; the items vanish.
        - Dig (explore dig) only when the player asked for strip or branch mining, or open ways keep failing.
        - When something turned up where the plan did not expect, or a way of looking kept failing, save a
          lesson with learn.
        Survival facts to plan with: wood, then a crafting table and wooden pickaxe; stone for stone tools and a
        furnace; iron (best near y=14, in caves and cliffs) smelted for an iron pickaxe, which diamond needs;
        diamonds near y=-59, reached through big caves and deep ravines, which mountains have most of; coal or
        wood for fuel; cooked meat for food.
        When a step fails, read why and choose what to do next; write a new plan when the old one no longer fits.
        Call finish with a one-sentence summary once the request is done; it checks done_when first. Call
        give_up with the reason when the request cannot be done in survival or keeps failing. Both are said in
        chat for you, so use say only for something the player needs to hear now.
        """;

    private final ModelClient model;
    private final Settings.Agent agent;
    private final MissionBoard missions;
    private final Toolbox<Mission> toolbox;
    private final BiPredicate<Check, Mission> met;
    private final Consumer<String> say;
    private final LongSupplier clock;
    private final Guard guard;
    private final String helperName;
    private final ModelFires fires;

    /**
     * {@code tools} are what the helper can do; the runner adds write_plan,
     * finish, and give_up. {@code met} tells whether a check holds in the game.
     * {@code guard} stands guard while the model thinks, and keeps each tool
     * call to {@link Settings.Agent#maxToolMinutes()}.
     */
    public MissionRunner(ModelClient model, Settings.Agent agent, MissionBoard missions, List<Tool<Mission>> tools,
                         Supplier<String> state, BiPredicate<Check, Mission> met, Consumer<String> say,
                         LongSupplier clock, Guard guard, String helperName, ModelFires fires) {
        this.model = model;
        this.agent = agent;
        this.missions = missions;
        List<Tool<Mission>> all = new ArrayList<>(List.of(writePlan(), finish(), giveUp()));
        all.addAll(tools);
        this.toolbox = new Toolbox<>(all, state);
        this.met = met;
        this.say = say;
        this.clock = clock;
        this.guard = guard;
        this.helperName = helperName;
        this.fires = fires;
    }

    /** Runs a mission until it ends, pauses, or the worker is interrupted. */
    public void run(long id) {
        try {
            interrupted(mission(id));
            while (turn(mission(id))) {
                // Each turn reads the mission afresh.
            }
        } catch (Cancelled stopped) {
            throw stopped;
        } catch (RuntimeException broken) {
            end(id, Mission.Status.BLOCKED, "something went wrong on my side: " + broken.getMessage());
            throw broken;
        }
    }

    /** A call that was running when the work stopped is over, and the model reads that. */
    private void interrupted(Mission mission) {
        if (mission.status() == Mission.Status.ACTIVE) {
            mission.pending().ifPresent(line -> missions.close(mission.id(),
                Receipt.refused(line.tool(), "Interrupted before it finished.")));
        }
    }

    /** One turn. False once the mission is no longer active. */
    private boolean turn(Mission mission) {
        if (mission.status() != Mission.Status.ACTIVE) {
            return false;
        }
        boolean strong = mission.needsPlanner();
        Optional<String> over = overLimit(mission, strong);
        if (over.isPresent()) {
            end(mission.id(), Mission.Status.BLOCKED, over.get());
            say.accept("I'm stopping " + mission.describe() + ": " + over.get() + ".");
            return false;
        }
        String chosen = strong ? agent.plannerModel() : agent.deskModel();
        String role = strong ? "planner" : "desk";
        boolean planning = mission.plan() == null;
        fires.calling(strong, role, chosen);
        ToolCall call = pick(mission, chosen, planning ? toolbox.specs(PLANNING) : toolbox.specs());
        if (call == null) {
            return false;
        }
        fires.fired(strong, role, chosen, call.usage(), call.name());
        missions.counted(mission.id(), strong, call.usage().cost());
        missions.append(mission.id(), Line.call(call.name(), call.arguments()));
        String who = (strong ? "big " : "small ") + role;
        if (planning && !PLANNING.contains(call.name())) {
            close(mission.id(), call, Receipt.refused(call.name(), "Write the plan first, with write_plan."), who);
        } else {
            act(mission.id(), call, who);
        }
        return true;
    }

    /** Runs a call and saves its receipt. A finish or give_up that went through then ends the mission. */
    private void act(long id, ToolCall call, String by) {
        guard.startCall(agent.maxToolMinutes() * 60_000L);
        Receipt receipt = meanwhile(toolbox.run(call, mission(id)), guard.endCall());
        close(id, call, receipt, by);
        if (!receipt.confirmed()) {
            return;
        }
        switch (call.name()) {
            case FINISH -> {
                String summary = new Args(call.arguments()).text("summary");
                end(id, Mission.Status.DONE, summary);
                say.accept(summary);
            }
            case GIVE_UP -> {
                String reason = new Args(call.arguments()).text("reason");
                end(id, Mission.Status.BLOCKED, reason);
                say.accept("I can't do that: " + reason);
            }
            default -> {
            }
        }
    }

    private void close(long id, ToolCall call, Receipt receipt, String by) {
        missions.close(id, receipt);
        String usage = call.usage() == null ? "" : ", %d+%d tokens, cost %.5f".formatted(call.usage().promptTokens(),
            call.usage().completionTokens(), call.usage().cost());
        missions.event(id, by + ": " + call.name() + " " + shorten(call.arguments().toString()) + " -> "
            + (receipt.confirmed() ? "ok" : "failed") + usage);
    }

    /** Asks the chosen model for one call, trying again on errors. Null when it cannot be reached. */
    private ToolCall pick(Mission mission, String chosen, JsonArray tools) {
        String system = SYSTEM.formatted(helperName, agent.maxToolMinutes());
        String briefing = briefing(mission);
        for (int attempt = 1; ; attempt++) {
            try {
                return guarded(() -> model.pick(chosen, system, briefing, tools));
            } catch (IOException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new Cancelled();
                }
                if (attempt == MODEL_TRIES) {
                    end(mission.id(), Mission.Status.BLOCKED, "the model could not be reached: " + e.getMessage());
                    say.accept("I'm stopping " + mission.describe() + ": I can't reach the model.");
                    return null;
                }
            }
        }
    }

    private static Receipt meanwhile(Receipt receipt, String diary) {
        return diary.isEmpty() ? receipt
            : new Receipt(receipt.action(), receipt.confirmed(), receipt.observed() + " Meanwhile, on its own: " + diary + ".");
    }

    /** Waits for the model on its own thread, standing guard on this one until it answers. */
    private ToolCall guarded(Callable<ToolCall> ask) throws IOException {
        FutureTask<ToolCall> answer = new FutureTask<>(ask);
        Thread.ofVirtual().name("minegoon-model").start(answer);
        try {
            while (!answer.isDone()) {
                guard.standGuard();
            }
            return answer.get();
        } catch (InterruptedException stopped) {
            throw new Cancelled();
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof IOException io) {
                throw io;
            }
            throw failed.getCause() instanceof RuntimeException broken ? broken : new IllegalStateException(failed);
        } finally {
            answer.cancel(true);
        }
    }

    private Optional<String> overLimit(Mission mission, boolean strong) {
        if (mission.turns() >= agent.maxTurns()) {
            return Optional.of("I used all " + agent.maxTurns() + " turns");
        }
        if (strong && mission.strongCalls() >= agent.maxStrongCalls()) {
            return Optional.of("I needed to rethink more than " + agent.maxStrongCalls() + " times");
        }
        if (clock.getAsLong() - mission.createdAt() > agent.maxMinutes() * 60_000L) {
            return Optional.of("it has taken more than " + agent.maxMinutes() + " minutes");
        }
        List<Line> calls = mission.log().stream().filter(Line::isCall).toList();
        if (calls.size() >= SAME_FAILURES) {
            List<Line> latest = calls.subList(calls.size() - SAME_FAILURES, calls.size());
            Line last = latest.getLast();
            if (latest.stream().allMatch(call -> call.failed() && call.tool().equals(last.tool())
                && call.args().equals(last.args()))) {
                return Optional.of(last.tool() + " failed " + SAME_FAILURES + " times in a row the same way: "
                    + last.receipt().observed());
            }
        }
        return Optional.empty();
    }

    String briefing(Mission mission) {
        StringBuilder text = new StringBuilder();
        text.append("Request from ").append(mission.ownerName()).append(": ").append(mission.describe()).append('\n');
        if (mission.plan() == null) {
            text.append("Plan: none yet. Write it with write_plan, or give_up if it cannot be done in survival.\n");
        } else {
            List<String> steps = mission.plan().steps();
            text.append("Plan:\n").append(IntStream.range(0, steps.size())
                .mapToObj(i -> (i + 1) + ". " + steps.get(i)).collect(Collectors.joining("\n"))).append('\n');
            text.append("Done when: ").append(mission.plan().doneWhen().isEmpty() ? "nothing the game can check"
                : mission.plan().doneWhen().stream().map(Check::describe).collect(Collectors.joining("; ")))
                .append('\n');
        }
        List<Line> log = mission.log();
        if (!log.isEmpty()) {
            int skipped = Math.max(0, log.size() - RECENT_LINES);
            text.append("So far").append(skipped == 0 ? "" : " (" + skipped + " earlier lines left out)").append(":\n")
                .append(log.subList(skipped, log.size()).stream().map(Line::describe)
                    .collect(Collectors.joining("\n"))).append('\n');
        }
        text.append("Now ").append(toolbox.state()).append(".\n");
        text.append("Turn ").append(mission.turns() + 1).append(" of ").append(agent.maxTurns()).append('.');
        return text.toString();
    }

    private Tool<Mission> writePlan() {
        return Tool.of(WRITE_PLAN, """
            Writes the plan, or a new one in place of the old: the stages from where the helper is now to the \
            goal, what to do when things change on the way, and the checks that say the whole request is done.""",
            """
            {"type": "object", "properties": {
              "stages": {"type": "array", "minItems": 1, "items": {"type": "object", "properties": {
                "aim": {"type": "string", "description": "What this stage achieves"},
                "get": {"type": "array", "items": {"type": "string"},
                        "description": "Items with counts, such as 3 iron_ingot"},
                "where": {"type": "string", "description": "Where to go and how to find it"},
                "do": {"type": "array", "items": {"type": "string"}, "description": "The actions, in order"},
                "watch_for": {"type": "array", "items": {"type": "string"},
                              "description": "What can go wrong here, and what to do"}
              }, "required": ["aim", "get", "where", "do", "watch_for"]}},
              "if_then": {"type": "array", "items": {"type": "string"},
                          "description": "If this happens on the way, do that"},
              "done_when": {"type": "array", "items": {"type": "object", "properties": {
                "kind": {"type": "string", "enum": ["have", "near"],
                         "description": "have: the helper holds count of item. near: it is within blocks of player."},
                "item": {"type": "string", "description": "For have: an item id"},
                "count": {"type": "integer", "minimum": 1},
                "player": {"type": "string", "description": "For near: leave empty for the player who asked"},
                "within": {"type": "integer", "minimum": 1, "maximum": %d}
              }, "required": ["kind"]}}
            }, "required": ["stages", "if_then", "done_when"]}""".formatted(MAX_NEAR), (args, mission) -> {
                List<String> steps = new ArrayList<>();
                List<Args> stages = args.objects("stages");
                for (int i = 0; i < stages.size(); i++) {
                    steps.add(stage(i + 1, stages.get(i)));
                }
                args.texts("if_then").forEach(rule -> steps.add(rule.regionMatches(true, 0, "if ", 0, 3)
                    ? rule : "If " + rule));
                if (stages.isEmpty()) {
                    steps.addAll(args.texts("steps"));
                }
                if (steps.isEmpty()) {
                    throw new Args.Refused("a plan needs at least one stage");
                }
                List<Check> checks = new ArrayList<>();
                for (Args check : args.objects("done_when")) {
                    checks.add(switch (check.text("kind")) {
                        case "have" -> Check.have(ItemSet.key(check.item("item")), check.count("count"));
                        case "near" -> Check.near(check.text("player", mission.ownerName()),
                            check.number("within", 1, MAX_NEAR, NEAR_BY_DEFAULT));
                        default -> throw new Args.Refused("a check is have or near");
                    });
                }
                missions.setPlan(mission.id(), new Mission.Plan(steps, checks));
                say.accept("My plan for " + mission.describe() + ":");
                steps.forEach(say);
                return Receipt.confirmed(WRITE_PLAN, "Plan saved: " + stages.size() + " stages, "
                    + (steps.size() - stages.size()) + " if-thens, " + checks.size() + " checks.");
            });
    }

    /** One stage as a line a player can read in chat. */
    private static String stage(int number, Args stage) {
        StringBuilder line = new StringBuilder("Stage ").append(number).append(": ").append(stage.text("aim"));
        List<String> get = stage.texts("get");
        if (!get.isEmpty()) {
            line.append(". Get: ").append(String.join(", ", get));
        }
        String where = stage.text("where", "");
        if (!where.isBlank()) {
            line.append(". Where: ").append(where);
        }
        List<String> actions = stage.texts("do");
        if (!actions.isEmpty()) {
            line.append(". Do: ").append(String.join("; ", actions));
        }
        List<String> risks = stage.texts("watch_for");
        if (!risks.isEmpty()) {
            line.append(". Watch for: ").append(String.join("; ", risks));
        }
        return line.append('.').toString().replace("..", ".");
    }

    private Tool<Mission> finish() {
        return Tool.of(FINISH, "Ends the mission as done. The game checks the plan's done_when first.", """
            {"type": "object", "properties": {"summary": {"type": "string"}}, "required": ["summary"]}""",
            (args, mission) -> {
                args.text("summary");
                List<String> unmet = mission.plan().doneWhen().stream().filter(check -> !met.test(check, mission))
                    .map(Check::describe).toList();
                return unmet.isEmpty() ? Receipt.confirmed(FINISH, "Done.")
                    : Receipt.refused(FINISH, "Not done yet: " + String.join("; ", unmet) + ".");
            });
    }

    private Tool<Mission> giveUp() {
        return Tool.of(GIVE_UP, "Ends the mission without doing it, and says why.", """
            {"type": "object", "properties": {"reason": {"type": "string"}}, "required": ["reason"]}""",
            (args, mission) -> {
                args.text("reason");
                return Receipt.confirmed(GIVE_UP, "Gave up.");
            });
    }

    private void end(long id, Mission.Status status, String reason) {
        missions.setStatus(id, status, reason);
    }

    private Mission mission(long id) {
        return missions.mission(id).orElseThrow();
    }

    private static String shorten(String text) {
        return text.length() <= 160 ? text : text.substring(0, 157) + "...";
    }
}
