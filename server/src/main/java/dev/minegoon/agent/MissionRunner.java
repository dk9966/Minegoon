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
import dev.minegoon.jobs.Task;
import dev.minegoon.knowledge.Playbook;
import dev.minegoon.memory.Notebook;
import dev.minegoon.models.ModelClient;
import dev.minegoon.world.Pos;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.bukkit.Location;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Works a mission through on the foreman's worker thread, one tool call per
 * turn. Each turn the model gets a fresh, short briefing: the request, the
 * plan, one line per call so far with its receipt, and the helper's state
 * now. There is no chat history to reread, so a late turn costs what an early
 * one does, and a mission carries on after a restart from what is saved.
 *
 * The planner model writes the plan and takes every turn after something went
 * wrong or changed. The cheap model takes the turns where things go to plan.
 */
public final class MissionRunner {

    static final String WRITE_PLAN = "write_plan";
    static final String FINISH = "finish";
    static final String GIVE_UP = "give_up";
    /** Before there is a plan: writing one, giving up, the calls that only look, and asking the player. */
    private static final Set<String> PLANNING = Set.of(WRITE_PLAN, GIVE_UP, "plan_preview", "look_around", "inventory",
        MissionTools.ASK_PLAYER);
    private static final int MODEL_TRIES = 3;
    private static final int NEAR_BY_DEFAULT = 4;
    private static final int MAX_NEAR = 64;

    private static final String SYSTEM = """
        You control %s, a helper player in Minecraft Java 26.3 survival, to carry out one player's request.
        Each turn you call exactly one tool. The helper does it, and you read a receipt: what the game shows
        happened. Receipts are the truth, not what was hoped.
        First write the plan with write_plan. A plan is not the goal said again: it gets the helper from where
        it stands now, with what it holds now, to the goal. Before writing it, call plan_preview at most once or twice for what the
        player wants (for a set of armor or tools, the shared material is enough) to see every step from the current
        inventory and where each raw material is found; use inventory or look_around if you need more. For multi-item
        kit requests (several tools, food, and blocks in one ask), do not chain three separate plan_preview calls —
        preview once, then call write_plan promptly in the next tool turn. Then
        write stages in order, each with:
        - aim: what the stage achieves, such as "a stone pickaxe and a sword" or "24 diamonds";
        - get: every item the stage gathers, crafts, smelts or hunts, with counts, including tools, fuel, food
          and torches the later stages need, not only the end product;
        - where: where the helper goes and how it finds that place: biome, height (y), a forest, a cliff, a
          cave mouth or ravine, mountains, a structure, back to the player;
        - do: the actions, in order;
        - watch_for: what can go wrong in that place and what to do about it.
        Then if_then: what the helper does when things change along the way, at least for night, hunger, low
        health, a tool wearing out, creepers, skeletons and crowds of monsters, endermen (never look at them),
        lava and water underground, no way down found, getting lost, and dying with items on the ground.
        Survival tactics for the current turn appear under Playbook in the briefing; use those with receipts.
        For depth, stairs and descents through stone are fine when caves do not reach ore level; never strip or
        branch mine. Fight monsters that threaten the helper (shield, cover, recover); do not grind unrelated kills.
        The helper never breaks or hunts anything in a player's base, their builds and about 12 blocks around them,
        so plan to gather beyond that.
        Last, done_when: checks the game can test once the whole request is done (the helper has N of an item,
        or is within R blocks of a player). Choose checks that all hold at the end, after anything is handed
        over. Players read the plan in chat, so write it in plain words.
        get_items does long work on its own: it plans, gathers, crafts, smelts, and fights for everything an
        item needs, and packs what a dangerous trip takes before it goes. Ask it for the item the player wants,
        not for the parts; pass count exactly what done_when asks for (for example 6 cooked_beef when the check
        says at least 6 — not 10), with one exception: when several items need the same material from a long trip, such
        as diamonds for a set of diamond armor, first ask for all of that material in one call, so the helper
        goes down once, then ask for each item. When several stone tools and a furnace share wood and cobble
        (such as three stone pickaxes, a stone axe, and a furnace), use one get_items that gathers every log and
        cobble those stages need before separate craft stages — not three log hunts that repeat the same trees.
        For a starter kit with wood tools, furnace, iron, and cooked beef: gather only the cobblestone needed for stone
        picks and a furnace first, then raw iron and smelting (underground iron mining yields cobble as a side product),
        then top up any remaining cobblestone — not dozens of surface cobble blocks before descending for iron. Plan stone
        tools and iron before any hunt for beef; hunt animals only on the way when nearby, never as the first long roam
        before mining is ready.
        For nether portals use build_nether_portal when carrying obsidian and flint and steel — even if short on
        obsidian, do not plan a diamond pickaxe detour; gather lava and water to make more, or use what the kit
        provides. In the Nether, blaze rods come from blazes in a fortress (use spawner_profiler to find one);
        ender pearls come from piglin barter with gold ingots, not overworld endermen. For strongholds use
        follow_ender_eye with the eyes you hold — walk toward each throw, do not mine stone for filler work.
        For the End use activate_end_portal. To bring items back to spawn after a deep trip, use come_to — not
        another get_items diamond run.
        For starter shelters use build_hollow_box around the trip start with the planks and logs already in the kit \
        (a 5×5×3 hollow box needs about 64 oak planks — craft from oak_log in the inventory; never get_items for \
        dozens of planks or set done_when to torch). Bridge gaps with bridge_gap (omit axis to auto-detect the span \
        direction). For crop tasks use setup_crop_plot within three blocks of the trip start before individual \
        till_soil or plant_crop; you may still use use_bucket to pour or scoop water.
        For armor stands and moving markers, call nearby_entities then follow_entity with no seconds argument so it
        keeps running until the mission ends or the harness check passes — never pass seconds: 60 on an escort.
        come_to only names online players.
        Give get_items a search only when the player said how or where to look. Never strip or branch mine for ores.
        The helper should never die. Every turn, before anything else, read its health, food, the food points it
        carries, and Body in Now. Health only comes back while food is 18 or more, so food is what keeps it
        alive; a full stock is 20 food points, about three cooked meats. On its own the helper eats whenever it
        is hurt, picks off animals it passes while short of a full stock, and hunts once its food is gone, but
        you choose what comes next: call recover only when Body says health is low or the helper is out of edible
        food with a food bar under 18. Do not hunt or get cooked meat when the bar is 14 or higher and food is already
        in the inventory. For nether portals with obsidian and flint and steel, call build_nether_portal — do not
        get_items for more obsidian. For strongholds use follow_ender_eye; for the End use activate_end_portal. For
        reaching mining depth, use go_to_depth with the y from done_when — not get_items for diamond or other ore. After \
        depth is reached, use get_items with search cave and peak for diamonds. Never strip or branch mine for ore.
        When the request leaves a choice open that changes the plan, such as where to take it from, and a wrong
        guess would waste a long trip, ask_player, best before write_plan; otherwise decide yourself. Never ask
        what look_around, inventory or plan_preview can tell, or what the player already answered.
        When a step fails, read why, then try another way or write a new plan.
        Call finish with a one-sentence summary once the request is done; it checks done_when first. Call
        give_up with the reason when the request cannot be done in survival or keeps failing. Both are said in
        chat for you, so use say only for something the player needs to hear now.
        Do not call finish after only inventory, status, or look_around: search and explore steps must keep
        moving until done_when passes or you give_up with a real reason. Sub-tasks must not replace the
        player's main goal from the plan.
        """;

    private final ModelClient model;
    private final Settings.Agent agent;
    private final MissionBoard missions;
    private final Toolbox<Mission> toolbox;
    private final BiPredicate<Check, Mission> met;
    private final Consumer<String> say;
    private final LongSupplier clock;
    private final Supplier<String> helperName;
    private final ModelFires fires;
    private final Notebook notebook;
    private final Supervisor supervisor;
    private final Supplier<Optional<Location>> here;
    private final Runnable onMissionStart;
    private final Playbook playbook;
    private final BiFunction<Mission, String, Playbook.BodySnapshot> playbookBody;

    /**
     * {@code tools} are what the helper can do; the runner adds write_plan,
     * finish, and give_up. {@code met} tells whether a check holds in the game.
     */
    public MissionRunner(ModelClient model, Settings.Agent agent, MissionBoard missions, List<Tool<Mission>> tools,
                         Supplier<String> state, BiPredicate<Check, Mission> met, Consumer<String> say,
                         LongSupplier clock, Supplier<String> helperName, ModelFires fires) {
        this(model, agent, missions, tools, state, met, say, clock, helperName, fires, null, null,
            Optional::empty, () -> { }, null, null);
    }

    public MissionRunner(ModelClient model, Settings.Agent agent, MissionBoard missions, List<Tool<Mission>> tools,
                         Supplier<String> state, BiPredicate<Check, Mission> met, Consumer<String> say,
                         LongSupplier clock, Supplier<String> helperName, ModelFires fires, Notebook notebook,
                         Supervisor supervisor, Supplier<Optional<Location>> here, Runnable onMissionStart) {
        this(model, agent, missions, tools, state, met, say, clock, helperName, fires, notebook, supervisor, here,
            onMissionStart, null, null);
    }

    public MissionRunner(ModelClient model, Settings.Agent agent, MissionBoard missions, List<Tool<Mission>> tools,
                         Supplier<String> state, BiPredicate<Check, Mission> met, Consumer<String> say,
                         LongSupplier clock, Supplier<String> helperName, ModelFires fires, Notebook notebook,
                         Supervisor supervisor, Supplier<Optional<Location>> here, Runnable onMissionStart,
                         Playbook playbook, BiFunction<Mission, String, Playbook.BodySnapshot> playbookBody) {
        this.model = model;
        this.agent = agent;
        this.missions = missions;
        List<Tool<Mission>> all = new ArrayList<>(List.of(writePlan(), finish(), giveUp()));
        all.addAll(tools);
        this.toolbox = new Toolbox<>(all, state);
        this.met = met;
        this.say = say;
        this.clock = clock;
        this.helperName = helperName;
        this.fires = fires;
        this.notebook = notebook;
        this.supervisor = supervisor;
        this.here = here == null ? Optional::empty : here;
        this.onMissionStart = onMissionStart == null ? () -> { } : onMissionStart;
        this.playbook = playbook;
        this.playbookBody = playbookBody;
    }

    /** Runs a mission until it ends, pauses, or the worker is interrupted. */
    public void run(long id) {
        onMissionStart.run();
        try {
            carryOn(mission(id));
            while (turn(mission(id))) {
                // Each turn reads the mission afresh.
            }
        } catch (Cancelled stopped) {
            throw stopped;
        } catch (RuntimeException broken) {
            end(id, Task.Status.BLOCKED, "something went wrong on my side: " + broken.getMessage());
            throw broken;
        }
    }

    /**
     * A call that was running when the work stopped. One that was fetching a
     * task carries on with it; anything else is over, and the model reads that.
     */
    private void carryOn(Mission mission) {
        if (mission.status() != Task.Status.ACTIVE) {
            return;
        }
        mission.pending().ifPresent(line -> {
            if (line.task() == null) {
                missions.close(mission.id(), Receipt.refused(line.tool(), "Interrupted before it finished."));
            } else {
                act(mission.id(), new ToolCall(line.tool(), line.args(), null), "carried on");
            }
        });
    }

    /** One turn. False once the mission is no longer active. */
    private boolean turn(Mission mission) {
        if (mission.status() != Task.Status.ACTIVE) {
            return false;
        }
        boolean strong = mission.needsPlanner();
        Optional<String> over = overLimit(mission, strong);
        if (over.isPresent()) {
            end(mission.id(), Task.Status.BLOCKED, over.get());
            say.accept(PlayerMessages.missionStopped(mission, over.get()));
            return false;
        }
        String chosen = strong ? agent.plannerModel() : agent.deskModel();
        String role = strong ? "planner" : "desk";
        boolean planning = mission.plan() == null;
        ToolCall call = pick(mission, chosen, planning ? toolbox.specs(PLANNING) : toolbox.specs());
        if (call == null) {
            return false;
        }
        fires.fired(strong, role, chosen, call.usage(), call.name());
        missions.counted(mission.id(), strong, call.usage().cost());
        missions.append(mission.id(), Line.call(call.name(), call.arguments()));
        String who = (strong ? "big " : "small ") + role;
        if (planning && !PLANNING.contains(call.name())) {
            close(mission.id(), call, Receipt.refused(call.name(), "Write the plan first, with write_plan."), who, 0);
        } else {
            act(mission.id(), call, who);
        }
        return true;
    }

    /** Runs a call and saves its receipt. A finish or give_up that went through then ends the mission. */
    private void act(long id, ToolCall call, String by) {
        long started = System.nanoTime();
        Receipt receipt;
        try {
            receipt = toolbox.run(call, mission(id));
        } catch (Cancelled stopped) {
            receipt = Receipt.refused(call.name(), "Interrupted before it finished.");
            close(id, call, receipt, by, (System.nanoTime() - started) / 1_000_000L);
            throw stopped;
        }
        long durationMs = (System.nanoTime() - started) / 1_000_000L;
        close(id, call, receipt, by, durationMs);
        if (!receipt.confirmed()) {
            return;
        }
        switch (call.name()) {
            case FINISH -> {
                String summary = new Args(call.arguments()).text("summary");
                end(id, Task.Status.DONE, summary);
                say.accept(PlayerMessages.polishFinish(summary));
            }
            case GIVE_UP -> {
                String reason = new Args(call.arguments()).text("reason");
                end(id, Task.Status.BLOCKED, reason);
                say.accept("I can't do that: " + reason);
            }
            default -> {
            }
        }
    }

    private void close(long id, ToolCall call, Receipt receipt, String by) {
        close(id, call, receipt, by, 0);
    }

    private void close(long id, ToolCall call, Receipt receipt, String by, long durationMs) {
        missions.close(id, receipt, durationMs);
        String usage = call.usage() == null ? "" : ", %d+%d tokens, cost %.5f".formatted(call.usage().promptTokens(),
            call.usage().completionTokens(), call.usage().cost());
        missions.event(id, by + ": " + call.name() + " " + shorten(call.arguments().toString()) + " -> "
            + (receipt.confirmed() ? "ok" : "failed") + usage);
    }

    /** Asks the chosen model for one call, trying again on errors. Null when it cannot be reached. */
    private ToolCall pick(Mission mission, String chosen, JsonArray tools) {
        String system = SYSTEM.formatted(helperName.get());
        for (int attempt = 1; ; attempt++) {
            try {
                return model.pick(chosen, system, briefing(mission), tools);
            } catch (IOException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new Cancelled();
                }
                if (attempt == MODEL_TRIES) {
                    end(mission.id(), Task.Status.BLOCKED, "the model could not be reached: " + e.getMessage());
                    say.accept(PlayerMessages.missionStopped(mission, "the model could not be reached"));
                    return null;
                }
            }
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
        if (calls.size() >= 2) {
            Line last = calls.getLast();
            Line before = calls.get(calls.size() - 2);
            if (last.failed() && before.failed() && last.tool().equals(before.tool())
                && last.args().equals(before.args())) {
                return Optional.of(last.tool() + " failed twice the same way: " + last.receipt().observed());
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
        appendMemory(text, mission);
        text.append("Now ").append(toolbox.state()).append(".\n");
        text.append("Turn ").append(mission.turns() + 1).append(" of ").append(agent.maxTurns()).append('.');
        return text.toString();
    }

    private void appendMemory(StringBuilder text, Mission mission) {
        String upcoming = mission.log().stream().filter(Line::isCall).reduce((a, b) -> b).map(Line::tool).orElse("");
        if (notebook != null) {
            here.get().ifPresent(location -> {
                if (location.getWorld() != null) {
                    String section = notebook.briefingSection(mission, Pos.of(location), location.getWorld().getName(),
                        upcoming);
                    if (!section.isBlank()) {
                        text.append(section);
                    }
                }
            });
            List<Mission.Line> notes = mission.log().stream().filter(line -> !line.isCall()).toList();
            for (int i = Math.max(0, notes.size() - 5); i < notes.size(); i++) {
                text.append("note: ").append(notes.get(i).note()).append('\n');
            }
        } else if (!mission.log().isEmpty()) {
            text.append("So far:\n").append(mission.log().stream().map(Line::describe)
                .collect(Collectors.joining("\n"))).append('\n');
        }
        if (playbook != null && playbookBody != null) {
            Playbook.BodySnapshot body = playbookBody.apply(mission, upcoming);
            String section = playbook.select(mission.describe(), upcoming, body);
            if (!section.isBlank()) {
                text.append(section).append('\n');
            }
        }
        if (supervisor != null) {
            String advisories = supervisor.advisoryBlock();
            if (!advisories.isBlank()) {
                text.append(advisories);
            }
        }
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
                "kind": {"type": "string", "enum": ["have", "near", "y_at_most", "in_dimension", "milestone"],
                         "description": "have=item+count; near=player+within; y_at_most=y; in_dimension=dimension; milestone=item as id"},
                "item": {"type": "string", "description": "For have or milestone: an item or milestone id"},
                "count": {"type": "integer", "minimum": 1},
                "player": {"type": "string", "description": "For near: leave empty for the player who asked"},
                "within": {"type": "integer", "minimum": 1, "maximum": %d},
                "y": {"type": "integer", "description": "For y_at_most: maximum feet y"},
                "dimension": {"type": "string", "description": "For in_dimension"}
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
                Mission.Plan previous = mission.plan();
                for (Args check : args.objects("done_when")) {
                    checks.add(switch (check.text("kind")) {
                        case "have" -> Check.have(ItemSet.key(check.item("item")), check.count("count"));
                        case "near" -> Check.near(check.text("player", mission.ownerName()),
                            check.number("within", 1, MAX_NEAR, NEAR_BY_DEFAULT));
                        case "y_at_most" -> Check.yAtMost(check.number("y", -64, 320, -54));
                        case "in_dimension" -> Check.inDimension(check.text("dimension", "nether"));
                        case "milestone" -> Check.milestone(check.text("item", "stronghold"));
                        default -> throw new Args.Refused("a check is have, near, y_at_most, in_dimension, or milestone");
                    });
                }
                if (previous != null) {
                    for (Check kept : previous.doneWhen()) {
                        if (kept.kind() != Mission.Check.Kind.MILESTONE) {
                            continue;
                        }
                        boolean listed = checks.stream()
                            .anyMatch(c -> c.kind() == Mission.Check.Kind.MILESTONE
                                && c.item() != null && c.item().equalsIgnoreCase(kept.item()));
                        if (!listed && !met.test(kept, mission)) {
                            checks.add(kept);
                        }
                    }
                }
                boolean firstPlan = previous == null;
                missions.setPlan(mission.id(), new Mission.Plan(steps, checks));
                if (firstPlan) {
                    String firstAim = stages.isEmpty() ? steps.getFirst() : stages.getFirst().text("aim");
                    say.accept(PlayerMessages.missionOpening(mission, firstAim));
                }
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

    private void end(long id, Task.Status status, String reason) {
        missions.setStatus(id, status, reason);
    }

    private Mission mission(long id) {
        return missions.mission(id).orElseThrow();
    }

    private static String shorten(String text) {
        return text.length() <= 160 ? text : text.substring(0, 157) + "...";
    }
}
