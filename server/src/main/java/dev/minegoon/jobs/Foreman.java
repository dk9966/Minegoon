package dev.minegoon.jobs;

import dev.minegoon.Database;
import dev.minegoon.ItemSet;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Hands;
import dev.minegoon.jobs.Gate.Option;
import dev.minegoon.jobs.Gate.Proposal;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import dev.minegoon.knowledge.RoutePlans;
import dev.minegoon.knowledge.Notices;
import dev.minegoon.agent.PlayerMessages;
import dev.minegoon.models.Advisor;
import dev.minegoon.planner.CobbleGatherStaging;
import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.IronBeforeBulkCobblePolicy;
import dev.minegoon.planner.Planner;
import dev.minegoon.safety.Zones;
import dev.minegoon.trips.Bestiary;
import dev.minegoon.trips.FarmBuilder;
import dev.minegoon.trips.Farmer;
import dev.minegoon.trips.Farmhand;
import dev.minegoon.trips.Fighter;
import dev.minegoon.trips.Filler;
import dev.minegoon.trips.Food;
import dev.minegoon.trips.Gatherer;
import dev.minegoon.trips.PickaxeUpgradePolicy;
import dev.minegoon.trips.Homecoming;
import dev.minegoon.trips.Lender;
import dev.minegoon.trips.Prospector;
import dev.minegoon.trips.Reflexes;
import dev.minegoon.trips.Retreat;
import dev.minegoon.trips.Sleeper;
import dev.minegoon.trips.StonePickaxeGatherPolicy;
import dev.minegoon.trips.Vitals;
import dev.minegoon.harness.HarnessVerifier;
import dev.minegoon.harness.SnapshotExporter;
import dev.minegoon.memory.Notebook;
import dev.minegoon.world.Pos;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

/**
 * Runs the helper's work, one thing at a time, on a single worker thread.
 * Tasks go job by job off the board; every job is checked by the inspector.
 *
 * A task does not give up because it is hard. A failed job is retried, then
 * replanned from the inventory, then planned another way when one exists, and
 * the cycle starts again. When a search keeps coming up empty the tutor may ask
 * a model for advice once, and the answer becomes a lesson. When a scan finds
 * nothing, a village or an iron golem in sight can be taken if the task still
 * needs what it gives. A task only stops when a player stops it, or when no
 * plan for it exists at all.
 *
 * A mission runs on the same worker thread and fetches its tasks one by one,
 * so stopping, pausing, calling the helper over, and dying reach it too.
 */
public final class Foreman {

    /** The trips and actions the foreman hands work to. */
    public record Crew(Gatherer gatherer, Crafter crafter, Homecoming homecoming, Retreat retreat, Farmer farmer,
                       Farmhand farmhand, Filler filler, Sleeper sleeper, Fighter fighter, Prospector prospector,
                       FarmBuilder farmBuilder) {
    }

    private static final int SETTLE_AFTER = 4;
    private static final int SETTLE_TICKS = 20;
    private static final long RECOVER_WINDOW_MS = 55_000;
    private static final int RESPAWN_WAIT_TICKS = 100;
    private static final int OPEN_SKY = 12;
    /**
     * Tools from best to worst. The diamond and netherite rungs are only ever
     * held, never made here. Wooden tools are no upgrade: a wooden pickaxe is
     * only the way to stone, which the planner makes when it needs one. Swords
     * start at copper, since the stone axe the mining trip packs hits harder
     * than a stone sword.
     */
    private static final List<List<Material>> UPGRADES = List.of(
        List.of(Material.NETHERITE_PICKAXE, Material.DIAMOND_PICKAXE, Material.IRON_PICKAXE,
            Material.COPPER_PICKAXE, Material.STONE_PICKAXE),
        List.of(Material.NETHERITE_SWORD, Material.DIAMOND_SWORD, Material.IRON_SWORD, Material.COPPER_SWORD),
        List.of(Material.SHIELD));
    /** What each upgrade is made from that another job may also want. */
    private static final Map<Material, Set<Material>> UPGRADE_FROM = Map.of(
        Material.NETHERITE_PICKAXE, Set.of(Material.DIAMOND, Material.NETHERITE_INGOT),
        Material.DIAMOND_PICKAXE, Set.of(Material.DIAMOND),
        Material.IRON_PICKAXE, Set.of(Material.IRON_INGOT, Material.RAW_IRON),
        Material.COPPER_PICKAXE, Set.of(Material.COPPER_INGOT, Material.RAW_COPPER),
        Material.STONE_PICKAXE, Set.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE),
        Material.NETHERITE_SWORD, Set.of(Material.DIAMOND, Material.NETHERITE_INGOT),
        Material.DIAMOND_SWORD, Set.of(Material.DIAMOND),
        Material.IRON_SWORD, Set.of(Material.IRON_INGOT, Material.RAW_IRON),
        Material.COPPER_SWORD, Set.of(Material.COPPER_INGOT, Material.RAW_COPPER),
        Material.SHIELD, Set.of(Material.IRON_INGOT, Material.RAW_IRON));
    private static final Set<Material> NEVER_MADE = Set.of(Material.NETHERITE_PICKAXE, Material.DIAMOND_PICKAXE,
        Material.NETHERITE_SWORD, Material.DIAMOND_SWORD);
    /** A sword or an axe: the fighter swings either. */
    private static final ItemSet AXES = ItemSet.of(Tag.ITEMS_AXES.getValues());
    private static final ItemSet PICKAXES = ItemSet.of(Tag.ITEMS_PICKAXES.getValues());
    private static final ItemSet WEAPONS = ItemSet.of(Tag.ITEMS_SWORDS.getValues()).union(AXES);
    /** Logs enough that making an axe first saves time over chopping them all by hand. */
    private static final int AXE_WORTH = 16;
    private static final Duration AXE_WAIT = Duration.ofSeconds(30);
    private static final Option GOT_IT = new Option("got_it", "use what I got from the player", "Got it, thanks.");
    private static final List<Lender.Kind> KIT = List.of(Lender.Kind.SHIELD, Lender.Kind.HELMET,
        Lender.Kind.CHESTPLATE, Lender.Kind.LEGGINGS, Lender.Kind.BOOTS);

    private final Body body;
    private final Mover mover;
    private final JobBoard board;
    private final MissionBoard missions;
    private final Inspector inspector;
    private final Planner planner;
    private final RoutePlans routePlans;
    private final Crew crew;
    private final Gate gate;
    private final Tutor tutor;
    private final Zones zones;
    private final Results results;
    private final Database db;
    private final Notebook notebook;
    private final Logger log;
    private final Set<Long> supplied = new HashSet<>();
    private final Set<Long> upgraded = new HashSet<>();
    /** Recover jobs already put to the gate. */
    private final Set<Long> weighed = new HashSet<>();
    /** Gear kinds the player was already offered the chance to lend this task. */
    private final Set<Lender.Kind> decided = EnumSet.noneOf(Lender.Kind.class);
    /** Tasks whose first trip packed what only the surface has, for every trip. */
    private final Set<Long> packed = new HashSet<>();
    /** Jobs queued to pack supplies rather than for the goal itself. */
    private final Set<Long> packingJobs = new HashSet<>();
    /** Crafts queued by a detour. A failure ends that craft and the task carries on. */
    private final Set<Long> detours = new HashSet<>();
    private final Stall stall = new Stall();
    private Thread worker;
    private LongConsumer missionRunner = id -> {
    };
    private boolean feeding;
    private boolean replacingTool;
    /** When it stops waiting for someone to hand it an axe. Null until it has asked. */
    private Instant axeBy;
    private boolean axeDecided;
    /** What the last kit check found missing, and whether it was night. */
    private String lastKit;
    private final boolean lab;

    public Foreman(Body body, Mover mover, JobBoard board, MissionBoard missions, Inspector inspector, Planner planner,
                   RoutePlans routePlans, Crew crew, Gate gate, Tutor tutor, Zones zones, Results results, Database db,
                   Notebook notebook, Logger log, boolean lab) {
        this.body = body;
        this.mover = mover;
        this.board = board;
        this.missions = missions;
        this.inspector = inspector;
        this.planner = planner;
        this.routePlans = routePlans;
        this.crew = crew;
        this.gate = gate;
        this.tutor = tutor;
        this.zones = zones;
        this.results = results;
        this.db = db;
        this.notebook = notebook;
        this.log = log;
        this.lab = lab;
    }

    /** How a mission runs on the worker thread, until it ends or the worker is interrupted. */
    public void runMissionsWith(LongConsumer runner) {
        missionRunner = runner;
    }

    public synchronized void get(Request request) {
        endMission(Task.Status.CANCELLED, "replaced by a new request");
        long id = post(request);
        launch("task-" + id, () -> fetch(id));
    }

    /** Starts a mission for a spoken request in place of whatever was running. Returns its id. */
    public synchronized long undertake(UUID owner, String ownerName, Location home, String request) {
        endMission(Task.Status.CANCELLED, "replaced by a new request");
        board.current().ifPresent(old -> finish(old.id(), Task.Status.CANCELLED, "replaced by a new request"));
        Location missionHome = owner == null && lab
            ? body.main().call(() -> body.helper().spawnPoint()) : home;
        long id = missions.create(owner, ownerName, missionHome, request);
        launch("mission-" + id, () -> missionRunner.accept(id));
        return id;
    }

    /** Puts a task on the board in place of the one there. It starts once something fetches it. */
    public synchronized long post(Request request) {
        board.current().ifPresent(old -> finish(old.id(), Task.Status.CANCELLED, "replaced by a new request"));
        tutor.newTask();
        return board.createTask(request);
    }

    /**
     * Runs one task to its end on the calling worker thread: planned first when
     * it has no plan yet, otherwise from where it stopped. A paused task carries
     * on. Returns the task as it ended, or as it was paused again.
     */
    /**
     * Ends the task immediately when the goal is already in the bag (for example
     * a craft step finished while a get_items call was waiting), otherwise runs it.
     */
    public Task fetchWhenReady(long taskId, ItemSet goals, int count) {
        if (inspector.have(goals) >= count) {
            Task task = board.task(taskId).orElseThrow();
            if (!task.status().finished()) {
                finish(taskId, Task.Status.DONE, null);
            }
            return board.task(taskId).orElseThrow();
        }
        return fetch(taskId);
    }

    public Task fetch(long taskId) {
        Task task = board.task(taskId).orElseThrow();
        if (task.status().finished()) {
            return task;
        }
        if (task.status() == Task.Status.PAUSED) {
            board.setStatus(taskId, Task.Status.ACTIVE, null);
        }
        resetSupplies();
        if (inspector.have(board.task(taskId).orElseThrow().goalItems()) >= board.task(taskId).orElseThrow().count()) {
            finish(taskId, Task.Status.DONE, null);
            return board.task(taskId).orElseThrow();
        }
        if (board.jobs(taskId).isEmpty()) {
            if (craftGoalFromStock(taskId)) {
                work(taskId);
                return board.task(taskId).orElseThrow();
            }
            if (!board.jobs(taskId).isEmpty()) {
                work(taskId);
                return board.task(taskId).orElseThrow();
            }
            if (task.missionId() == null) {
                say("On it: " + task.describe() + ".");
            }
            if (!feasible(taskId) || !replan(taskId, Set.of())) {
                return board.task(taskId).orElseThrow();
            }
        }
        work(taskId);
        return board.task(taskId).orElseThrow();
    }

    /**
     * Every so often while a task runs: says what it is doing, asks the model
     * for an idea when nothing has moved for a while, and gives up after longer.
     * Not on the worker thread.
     */
    public void watch() {
        Optional<Task> active = board.current().filter(task -> task.status() == Task.Status.ACTIVE);
        if (active.isEmpty()) {
            stall.idle();
            return;
        }
        Task task = active.get();
        int done = (int) board.jobs(task.id()).stream().filter(job -> job.status() == Job.Status.DONE).count();
        int have = inspector.have(task.goalItems());
        switch (stall.check(task.id(), done, have, System.currentTimeMillis())) {
            case REPORT -> say("Still on " + task.describe() + ": "
                + board.next(task.id()).map(this::progress).orElse("finishing up") + ".");
            case ASK -> board.next(task.id()).ifPresent(job -> tutor.consult(crew.prospector().subject(job.step()),
                    "nothing has moved in 10 minutes on " + job.step().describe(), () -> board.countModelCall(task.id()))
                .ifPresent(note -> say("New idea: " + note)));
            case GIVE_UP -> giveUp(task);
            case NOTHING -> {
            }
        }
    }

    /** A mission's task that gave up goes back to the mission, which reads how it ended. */
    private synchronized void giveUp(Task task) {
        launch("give-up", () -> {
            String reason = "no progress in " + Stall.GIVE_UP_MS / 60_000 + " minutes";
            finish(task.id(), Task.Status.BLOCKED, reason);
            say("I've made no progress on " + task.describe() + " in " + Stall.GIVE_UP_MS / 60_000
                + " minutes, so I'm stopping.");
            if (task.missionId() != null) {
                missionRunner.accept(task.missionId());
            }
        });
    }

    /**
     * When the planner has no way to the goal, or the knowledge file says nothing
     * about something the plan has to find, asks the model whether the task can
     * be done at all. A no stops it with the reason. A yes that names the blocks
     * an unknown item drops from teaches the planner to mine them. True to go ahead.
     */
    private boolean feasible(long taskId) {
        Task task = board.task(taskId).orElseThrow();
        if (canCraftGoalFromStock(task)) {
            return true;
        }
        String subject;
        String problem;
        ItemSet unsourced = null;
        try {
            List<Step> steps = planner.plan(task.goalItems(), task.count(), body.main().call(this::inventory), Set.of());
            List<String> unknown = tutor.unknown(steps.stream().filter(Foreman::inTheWorld)
                .map(step -> crew.prospector().subject(step)).toList());
            if (unknown.isEmpty()) {
                return true;
            }
            subject = unknown.getFirst();
            problem = "the plan needs " + subject + ", and nothing is known about where to find it";
        } catch (Planner.Unplannable none) {
            subject = ItemSet.key(task.goal());
            problem = "no recipe or source is known: " + none.getMessage();
            unsourced = none.unknown().orElse(null);
        }
        Optional<Advisor.Verdict> verdict = tutor.assess(task.describe(), subject, problem,
            () -> board.countModelCall(taskId));
        if (verdict.isEmpty()) {
            return true;
        }
        Advisor.Verdict answer = verdict.get();
        if (!answer.possible()) {
            finish(taskId, Task.Status.BLOCKED, answer.reason());
            say("I can't get " + task.describe() + ": " + answer.reason());
            return false;
        }
        say(answer.reason());
        if (unsourced != null && !answer.blocks().isEmpty()) {
            planner.learn(unsourced, answer.blocks());
        }
        return true;
    }

    public synchronized void stop() {
        stop("stopped by a player");
    }

    public synchronized void stop(String reason) {
        String why = reason == null || reason.isBlank() ? "stopped by a player" : reason.trim();
        boolean finishedOk = missions.current().map(m -> m.status() == Task.Status.DONE).orElse(false)
            || board.current().map(t -> t.status() == Task.Status.DONE).orElse(false);
        halt();
        if (finishedOk && harnessTimeoutReason(why)) {
            endMission(Task.Status.CANCELLED, why);
            board.current().ifPresent(stopped -> finish(stopped.id(), Task.Status.CANCELLED, why));
            return;
        }
        if (harnessTimeoutReason(why) && followEntityMetHarnessGoal()) {
            endMission(Task.Status.CANCELLED, why);
            board.current().ifPresent(stopped -> finish(stopped.id(), Task.Status.CANCELLED, why));
            return;
        }
        Optional<String> mission = endMission(Task.Status.CANCELLED, why);
        Optional<Task> task = board.current();
        task.ifPresent(stopped -> finish(stopped.id(), Task.Status.CANCELLED, why));
        mission.or(() -> task.map(Task::describe)).ifPresentOrElse(
            what -> say(PlayerMessages.workStopped(what, why)),
            () -> say("I'm not working on anything."));
    }

    private static boolean harnessTimeoutReason(String why) {
        if (why == null) {
            return false;
        }
        String lower = why.toLowerCase(Locale.ROOT);
        return (lower.contains("harness") && lower.contains("timeout")) || lower.contains("trip timeout");
    }

    private boolean followEntityMetHarnessGoal() {
        Optional<Mission> mission = missions.current();
        if (mission.isEmpty()) {
            return false;
        }
        boolean following = mission.get().pending().map(line -> "follow_entity".equals(line.tool())).orElse(false);
        if (!following) {
            following = mission.get().log().stream().anyMatch(line -> "follow_entity".equals(line.tool()));
        }
        if (!following) {
            return false;
        }
        return body.main().call(() -> HarnessVerifier.followAnchorMet(body.player()));
    }

    public synchronized void pause() {
        if (pauseActive("paused by a player")) {
            say("Paused. Say resume when you want me to carry on.");
        } else {
            say("I'm not working on anything.");
        }
    }

    public synchronized void resume() {
        Optional<Mission> mission = missions.current().filter(paused -> paused.status() == Task.Status.PAUSED);
        if (mission.isPresent()) {
            long id = mission.get().id();
            missions.setStatus(id, Task.Status.ACTIVE, null);
            say("Carrying on with " + mission.get().describe() + ".");
            launch("mission-" + id, () -> missionRunner.accept(id));
            return;
        }
        board.current().filter(task -> task.status() == Task.Status.PAUSED).ifPresentOrElse(task -> {
            board.setStatus(task.id(), Task.Status.ACTIVE, null);
            say("Carrying on with " + task.describe() + ".");
            launch("task-" + task.id(), () -> carryOn(task));
        }, () -> say("Nothing is paused."));
    }

    /** Picks up an active mission or task after a server restart. */
    public synchronized void resumeAfterRestart() {
        Optional<Mission> mission = missions.current().filter(active -> active.status() == Task.Status.ACTIVE);
        if (mission.isPresent()) {
            long id = mission.get().id();
            launch("mission-" + id, () -> {
                awaitStanding();
                say("Picking up where I left off: " + mission.get().describe() + ".");
                missionRunner.accept(id);
            });
            return;
        }
        board.current().filter(task -> task.status() == Task.Status.ACTIVE)
            .ifPresent(task -> launch("task-" + task.id(), () -> {
                awaitStanding();
                say("Picking up where I left off: " + task.describe() + ".");
                carryOn(task);
            }));
    }

    public synchronized void come(UUID player) {
        pauseActive("called over by a player");
        launch("come", () -> {
            Location fallback = board.current().map(Task::home).or(() -> board.latest().map(Task::home))
                .orElseGet(() -> body.main().call(() -> body.player().getLocation()));
            crew.homecoming().goBack(player, player == null ? fallback : null);
            say("Here.");
        });
    }

    /** Hands over up to {@code count} of what the last task got. */
    public void give(UUID player, int count) {
        board.latest().map(Task::goalItems).ifPresentOrElse(items -> give(player, items, count),
            () -> say("I have nothing to hand over."));
    }

    /** Hands over up to {@code count} of the items. Holding none, it says so and keeps working. */
    public void give(UUID player, ItemSet items, int count) {
        if (inspector.have(items) == 0) {
            say("I have no " + items.name() + " to hand over.");
            return;
        }
        handOver(player, items, count);
    }

    private synchronized void handOver(UUID player, ItemSet items, int count) {
        pauseActive("handing items over");
        launch("give", () -> {
            int handed = crew.homecoming().deliver(player, null, items, count);
            say(handed == 0 ? "I have no " + items.name() + " to hand over."
                : "Here you go: " + handed + " " + items.name() + ".");
        });
    }

    /** Picks the ripe crops around a spot and plants them again, then waits there. */
    public synchronized void harvest(Location around, int radius) {
        pauseActive("tending the crops");
        launch("harvest", () -> {
            Farmhand.Harvest done = crew.farmhand().harvest(Pos.of(around), radius);
            say(done.picked() + done.planted() == 0
                ? "Nothing here needed picking or planting. I'll wait here."
                : "Done: picked " + done.picked() + " and planted " + done.planted() + ". I'll wait here.");
        });
    }

    /** Feeds the animals around a spot so they breed, then waits there. */
    public synchronized void feed(Location around, int radius) {
        pauseActive("feeding the animals");
        launch("feed", () -> {
            Farmhand.Feeding done = crew.farmhand().feed(Pos.of(around), radius);
            List<String> lines = new ArrayList<>();
            if (done.fed() > 0) {
                lines.add("Fed " + done.fed() + " animals.");
            } else if (done.unfed().isEmpty()) {
                lines.add("No pairs of grown animals here are ready to breed.");
            }
            if (!done.unfed().isEmpty()) {
                lines.add("I have nothing to feed these with: " + done.unfed().stream()
                    .map(kind -> kind.getKey().getKey().replace('_', ' '))
                    .collect(Collectors.joining(", ")) + ". Drop me some food and say feed again.");
            }
            lines.add("I'll wait here.");
            say(String.join(" ", lines));
        });
    }

    /** Builds the mob farm in place of the current job, or says what it still needs for one. */
    public synchronized void buildFarm() {
        pauseActive("building a mob farm");
        launch("farm", () -> {
            List<String> missing = crew.farmBuilder().missing();
            if (!missing.isEmpty()) {
                say("For a mob farm I still need " + String.join(", ", missing) + ".");
                return;
            }
            say("Building a mob farm.");
            Pos wait = crew.farmBuilder().build();
            say("The mob farm is built. It runs while someone waits at " + wait + ", by the chest.");
        });
    }

    /** Practice only: fights each creature in turn and reports how each fight went. */
    public synchronized void spar(List<UUID> opponents, Consumer<Fighter.Tally> report) {
        pauseActive("sparring");
        launch("spar", () -> {
            for (UUID opponent : opponents) {
                Fighter.Tally tally = crew.fighter().fight(opponent);
                report.accept(tally);
                if (tally.died()) {
                    return;
                }
            }
        });
    }

    /** Practice only: runs one drill in place of the current job. */
    public synchronized void drill(String name, Runnable drill) {
        pauseActive(name);
        launch(name, drill);
    }

    /**
     * Called the moment the helper dies, before it respawns. A task goes back
     * for the things first. A mission with no task running is told where it
     * died, and carries on once the things are picked up or given up on.
     */
    public synchronized void onDeath(Location spot) {
        halt();
        Step.Recover recover = new Step.Recover(spot.getWorld().getName(), spot.getBlockX(), spot.getBlockY(),
            spot.getBlockZ(), System.currentTimeMillis() + RECOVER_WINDOW_MS);
        Optional<Task> active = board.current().filter(task -> task.status() == Task.Status.ACTIVE);
        if (active.isPresent()) {
            Task task = active.get();
            board.countDeath(task.id());
            packed.remove(task.id());
            board.addFront(task.id(), recover);
            launch("task-" + task.id(), () -> {
                awaitStanding();
                say("I died.");
                carryOn(task);
            });
            return;
        }
        Optional<Mission> mission = missions.current().filter(running -> running.status() == Task.Status.ACTIVE);
        mission.ifPresent(running -> {
            missions.countDeath(running.id());
            missions.append(running.id(), Mission.Line.note(
                "died at " + spot.getBlockX() + " " + spot.getBlockY() + " " + spot.getBlockZ()));
        });
        launch("recover", () -> {
            awaitStanding();
            try {
                crew.homecoming().recover(recover, crew.retreat());
            } catch (ActionFailed lost) {
                if (mission.isEmpty()) {
                    throw lost;
                }
                missions.append(mission.get().id(), Mission.Line.note(lost.getMessage()));
            }
            mission.ifPresent(running -> missionRunner.accept(running.id()));
        });
    }

    public Optional<Task> current() {
        return board.current();
    }

    public List<Task> recent(int limit) {
        return board.recent(limit);
    }

    /** What the helper would do for this request, given what it holds now. */
    public Cookbook cookbook() {
        return planner.cookbook();
    }

    private boolean stoneOrBetterPickHeld() {
        return body.main().call(() -> {
            Player player = body.player();
            if (player == null) {
                return false;
            }
            for (Material type : List.of(Material.STONE_PICKAXE, Material.COPPER_PICKAXE, Material.IRON_PICKAXE,
                Material.DIAMOND_PICKAXE, Material.NETHERITE_PICKAXE)) {
                if (Hands.count(player, ItemSet.of(type)) > 0) {
                    return true;
                }
            }
            return false;
        });
    }

    public List<Step> preview(String itemWords, int count) throws Planner.Unplannable {
        ItemSet goals = ItemSet.resolve(itemWords)
            .orElseThrow(() -> Planner.Unplannable.unknown("unknown item " + itemWords));
        return planner.plan(goals, count, body.main().call(this::inventory), Set.of());
    }

    /** Stops the worker without changing any task, so an active task resumes after a restart. */
    public synchronized void shutdown() {
        halt();
    }

    public List<String> status() {
        List<String> lines = new ArrayList<>();
        missions.current().ifPresent(mission -> lines.add(state(mission.status(), mission.reason()) + " on "
            + mission.describe() + ", turn " + mission.turns() + "."));
        board.current().ifPresent(task -> lines.add(state(task.status(), task.reason()) + " on " + task.describe()
            + ": " + board.next(task.id()).map(this::progress).orElse("finishing up") + "."));
        lines.add((lines.isEmpty() ? "Idle. " : "") + vitals());
        return lines;
    }

    /** The plan of the mission under way, or else the last one, a line a stage, for a player to read. */
    public List<String> plan() {
        Optional<Mission> mission = missions.current().or(() -> missions.recent(1).stream().findFirst());
        if (mission.isEmpty() || mission.get().plan() == null) {
            return List.of("I have no plan written yet.");
        }
        List<String> lines = new ArrayList<>();
        lines.add("My plan for " + mission.get().describe() + ":");
        lines.addAll(mission.get().plan().steps());
        return lines;
    }

    private static String state(Task.Status status, String reason) {
        return status == Task.Status.PAUSED ? "Paused (" + reason + ")" : "Working";
    }

    private void resetSupplies() {
        feeding = false;
        replacingTool(false);
        axeBy = null;
        axeDecided = false;
        crew.retreat().await(null);
        lastKit = null;
        supplied.clear();
        upgraded.clear();
        weighed.clear();
        decided.clear();
        packed.clear();
        packingJobs.clear();
    }

    /**
     * Standing rules that are just how the game works: keep food on hand,
     * borrow gear rather than make it, replace a dying tool, get an axe before
     * a big log job, carry what a dangerous trip needs, and carry a weapon
     * after dark. Each one is put to the gate before it runs. Returns true when
     * it queued work in front.
     */
    private boolean prepare(Task task, Job job) {
        if (job.step() instanceof Step.Meal) {
            return false;
        }
        if (deferBeefUntilMiningReady(task, job)) {
            return true;
        }
        if (deferBulkCobbleForIron(task, job)) {
            return true;
        }
        List<Step> pending = board.jobs(task.id()).stream()
            .filter(j -> j.status() != Job.Status.DONE)
            .map(Job::step)
            .toList();
        if (IronGatherPreparePolicy.shouldPrependStonePickaxe(task.goal(), job.step(),
            inspector.have(ItemSet.of(Material.STONE_PICKAXE)),
            inspector.have(ItemSet.of(Material.IRON_PICKAXE)),
            pending) && inTheWorld(job.step())) {
            return prepend(task, ItemSet.of(Material.STONE_PICKAXE), 1,
                "I need a stone pickaxe before mining iron.");
        }
        if (job.step() instanceof Step.Gather gather) {
            StonePickRuntime picks = stonePickRuntime();
            if (IronGatherPreparePolicy.shouldPrependSpareStonePickaxe(task.goal(), job.step(), gather.count(),
                picks.ironOrDiamondPick(), picks.stone().stonePickCount(),
                picks.stone().totalRemainingDurability(), pending) && inTheWorld(job.step())) {
                int held = inspector.have(ItemSet.of(Material.STONE_PICKAXE));
                return prepend(task, ItemSet.of(Material.STONE_PICKAXE),
                    IronGatherPreparePolicy.spareStonePickProvisionCount(held),
                    "I need a spare stone pickaxe before descending for iron.");
            }
        }
        if (task.goal() == Material.COBBLESTONE && job.step() instanceof Step.Gather gather
            && gather.count() >= 12 && inspector.have(ItemSet.of(Material.STONE_PICKAXE)) < 1
            && inspector.have(ItemSet.of(Material.IRON_PICKAXE)) < 1
            && inspector.have(ItemSet.of(Material.WOODEN_PICKAXE)) >= 1
            && (inspector.have(ItemSet.of(Material.COBBLESTONE)) >= 3
                || PickaxeUpgradePolicy.bulkCobbleNeedsStonePick(gather.count()))) {
            return prepend(task, ItemSet.of(Material.STONE_PICKAXE), 1,
                "Bulk cobble needs a stone pickaxe, not a wooden one.");
        }
        if (!crew.retreat().needsMeal()) {
            feeding = false;
        } else if (!feeding && !task.goal().isEdible() && !onlyCraftingLeft(task) && !enderMissionReady(task)) {
            if (body.main().call(() -> shouldHuntForMeal(task))) {
                feeding = true;
                board.addFront(task.id(), new Step.Meal());
                say("I need food, so I'll eat before I carry on.");
                return true;
            }
        }
        // Drops despawn in five minutes, and a recover gives up after four, so the dropped things come first.
        if (job.step() instanceof Step.Recover) {
            return weighed.add(job.id()) && leaveBehind(task, job);
        }
        if (planGear(task) || upgrade(task, job) || axe(task, job)) {
            return true;
        }
        Material worn = wornTool(job);
        boolean usesTool = job.step() instanceof Step.Gather || job.step() instanceof Step.Hunt;
        if (usesTool && worn == null) {
            replacingTool(false);
        } else if (worn != null && !replacingTool) {
            replacingTool(true);
            if (replace(task, worn)) {
                return true;
            }
        }
        boolean packing = !enderMissionReady(task) || inspector.have(ItemSet.of(Material.ENDER_EYE)) < 4;
        return (packing && supply(task, job)) || (packing && kit(task, job));
    }

    /**
     * Back for the things where it died, or leave them. Leaving them plans the
     * task again from what is held. True when it left them.
     */
    private boolean leaveBehind(Task task, Job job) {
        return false;
    }

    /** Wooden picks become stone once three cobble are held — do not craft a second wooden pick. */
    private ItemSet pickaxeReplacement(Material worn) {
        if (worn == Material.WOODEN_PICKAXE && inspector.have(ItemSet.of(Material.STONE_PICKAXE)) < 1
            && inspector.have(ItemSet.of(Material.COBBLESTONE)) >= 3) {
            return ItemSet.of(Material.STONE_PICKAXE);
        }
        return ItemSet.of(worn);
    }

    private record StonePickRuntime(StonePickaxeGatherPolicy.StonePickState stone, boolean ironOrDiamondPick) {
    }

    private StonePickRuntime stonePickRuntime() {
        return body.main().call(() -> {
            org.bukkit.inventory.ItemStack[] storage = body.player().getInventory().getStorageContents();
            return new StonePickRuntime(StonePickaxeGatherPolicy.fromInventory(storage),
                StonePickaxeGatherPolicy.hasIronOrDiamondPick(storage));
        });
    }

    /** A replacement for a tool about to break: borrowed, or made if what is held can make one. */
    private boolean replace(Task task, Material worn) {
        if (worn == Material.STONE_PICKAXE && task.goal() == Material.IRON_INGOT) {
            List<Step> spare = provision(ItemSet.of(Material.STONE_PICKAXE), held(worn) + 1);
            if (spare != null && !spare.isEmpty()) {
                board.addAllFront(task.id(), spare);
                say("My stone pick is nearly gone — making another before more iron.");
                return true;
            }
        }
        String name = ItemSet.key(worn).replace('_', ' ');
        Set<Lender.Kind> kind = kinds(Set.of(worn));
        if (inspector.have(ItemSet.of(worn)) < 1 && Tag.ITEMS_PICKAXES.isTagged(worn)) {
            ItemSet replacement = pickaxeReplacement(worn);
            List<Step> urgent = provision(replacement, 1);
            if (urgent != null && !urgent.isEmpty()) {
                board.addAllFront(task.id(), urgent);
                say("My " + name + " broke — making another before I dig again.");
                return true;
            }
        }
        ItemSet craft = Tag.ITEMS_PICKAXES.isTagged(worn) ? pickaxeReplacement(worn) : ItemSet.of(worn);
        if (Tag.ITEMS_PICKAXES.isTagged(worn) && PickaxeUpgradePolicy.upgradeWoodenBeforeBreak(worn,
            inspector.have(ItemSet.of(Material.COBBLESTONE)), inspector.have(ItemSet.of(Material.STICK)))) {
            List<Step> stone = provision(ItemSet.of(Material.STONE_PICKAXE), 1);
            if (stone != null && !stone.isEmpty()) {
                board.addAllFront(task.id(), stone);
                say("My wooden pick is nearly gone — making a stone pick before I dig more.");
                return true;
            }
        }
        List<Step> steps = provision(craft, held(worn) + 1);
        if (steps != null && !steps.isEmpty() && worn == Material.STONE_PICKAXE && task.goal() == Material.IRON_INGOT) {
            board.addAllFront(task.id(), steps);
            say("My stone pick is nearly gone — making another before more iron.");
            return true;
        }
        if (steps == null && undecided(kind).isEmpty()) {
            say("My " + name + " is about to break and I can't make another yet, so I'll use it up.");
            return false;
        }
        Option useUp = new Option("skip", "use it up", steps == null
            ? "My " + name + " is about to break and I can't make another yet, so I'll use it up."
            : "I'll use my " + name + " up.");
        List<Option> options = steps == null ? List.of(useUp) : List.of(
            new Option("craft", "make another", "My " + name + " is about to break. I'll make another."), useUp);
        if (decideGear(task, "My " + name + " is about to break.", options, kind).equals("craft")) {
            board.addAllFront(task.id(), steps);
            return true;
        }
        return false;
    }

    /**
     * Gear the plan makes that the player may lend instead: a borrowed iron
     * pickaxe skips the whole wooden-to-stone chain, so borrowing plans the
     * task again from what is held. Not for gear the player asked for.
     */
    private boolean planGear(Task task) {
        Set<Material> crafted = new HashSet<>();
        for (Job job : unfinished(task.id())) {
            if (job.step() instanceof Step.Craft craft) {
                crafted.addAll(craft.output().members());
            }
        }
        crafted.removeAll(task.goalItems().members());
        Set<Lender.Kind> lacking = undecided(kinds(crafted));
        lacking.removeAll(kinds(body.main().call(this::inventory).keySet()));
        if (lacking.isEmpty()) {
            return false;
        }
        String names = lacking.stream().map(Lender.Kind::key).collect(Collectors.joining(" and a "));
        if (!decideGear(task, "My plan makes a " + names + ", which I don't have.", List.of(
                new Option("craft", "make it as planned", "")), lacking).equals(GOT_IT.id())) {
            return false;
        }
        replan(task.id(), task.avoid());
        return true;
    }

    /**
     * Something to fight with, a shield, and armor before a world job. The
     * player may lend what is missing. Otherwise, after dark, it makes a stone
     * axe, since nothing else keeps mobs off; shields come from the upgrade
     * rule and armor is never made here. Checked again whenever what is
     * missing changes, or night falls.
     */
    private boolean kit(Task task, Job job) {
        if (missionDepthOnly(task)) {
            return false;
        }
        if (job.step() instanceof Step.Craft || job.step() instanceof Step.Smelt) {
            return false;
        }
        if (!inTheWorld(job.step())) {
            return false;
        }
        Mission.Plan missionPlan = task.missionId() == null ? null
            : missions.mission(task.missionId()).map(Mission::plan).orElse(null);
        boolean stoneOrIronPick = inspector.have(ItemSet.of(Material.STONE_PICKAXE)) >= 1
            || inspector.have(ItemSet.of(Material.IRON_PICKAXE)) >= 1;
        if (ForemanKitPolicy.skipStoneAxeKit(crew.sleeper().night(), missionPlan, job.step(), stoneOrIronPick)) {
            return false;
        }
        if (task.goal() == Material.ENDER_PEARL || task.goal() == Material.BLAZE_ROD
            || task.goal() == Material.STONE_PICKAXE) {
            return false;
        }
        if (task.goal() == Material.DIAMOND && inspector.have(ItemSet.of(Material.IRON_INGOT)) < 1
            && inspector.have(ItemSet.of(Material.IRON_PICKAXE)) < 1
            && inspector.have(ItemSet.of(Material.RAW_IRON)) < 1) {
            return false;
        }
        if (task.goal() == Material.IRON_INGOT
            && body.main().call(() -> body.player().getLocation().getY() < 32)) {
            return false;
        }
        if (body.main().call(() -> body.player().getLocation().getY() < 32)
            && (ItemSet.key(task.goal()).equals("diamond") || job.step() instanceof Step.Gather)) {
            return false;
        }
        Set<Lender.Kind> held = kinds(body.main().call(this::inventory).keySet());
        Set<Lender.Kind> missing = EnumSet.noneOf(Lender.Kind.class);
        if (!hasWeapon() && !WEAPONS.contains(task.goal())) {
            missing.add(Lender.Kind.SWORD);
            missing.add(Lender.Kind.AXE);
        }
        KIT.stream().filter(kind -> !held.contains(kind) && !kind.holds(task.goal())).forEach(missing::add);
        boolean night = crew.sleeper().night();
        String key = missing + (night ? " at night" : "");
        if (missing.isEmpty() || key.equals(lastKit)) {
            return false;
        }
        lastKit = key;
        List<Step> axe = missing.contains(Lender.Kind.SWORD) ? provision(ItemSet.of(Material.STONE_AXE), 1) : null;
        Option skip = new Option("skip", "go without", "");
        Option craft = new Option("craft", "make a stone axe first",
            (night ? "It's night, so I'll" : "I'll") + " make a stone axe first.");
        List<Option> options = axe == null ? List.of(skip) : night ? List.of(craft, skip) : List.of(skip, craft);
        if (undecided(missing).isEmpty() && options.getFirst() == skip) {
            return false;
        }
        String situation = "I have " + lacking(missing) + (night ? ", and it's night." : ".");
        if (decideGear(task, situation, options, missing).equals("craft")) {
            board.addAllFront(task.id(), axe);
            return true;
        }
        return false;
    }

    /** What is missing, said the way a player would: "nothing to fight with, no shield, and no armor". */
    private static String lacking(Set<Lender.Kind> missing) {
        List<String> parts = new ArrayList<>();
        if (missing.contains(Lender.Kind.SWORD)) {
            parts.add("nothing to fight with");
        }
        if (missing.contains(Lender.Kind.SHIELD)) {
            parts.add("no shield");
        }
        List<Lender.Kind> armor = KIT.stream().filter(kind -> kind != Lender.Kind.SHIELD).toList();
        if (missing.containsAll(armor)) {
            parts.add("no armor");
        } else {
            armor.stream().filter(missing::contains).forEach(kind -> parts.add("no " + kind.key()));
        }
        return parts.size() == 1 ? parts.getFirst()
            : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
    }

    /**
     * Puts a rule about gear to the gate. For kinds the player has not been
     * offered yet this task, it also offers {@link #GOT_IT}, which holds only
     * when the helper now has more of them; otherwise the rule's first option
     * stands.
     */
    private String decideGear(Task task, String situation, List<Option> options, Set<Lender.Kind> kinds) {
        Set<Lender.Kind> open = undecided(kinds);
        if (open.isEmpty()) {
            return decide(new Proposal(task, situation, options));
        }
        decided.addAll(open);
        int before = gearHeld(open);
        List<Option> offered = new ArrayList<>(options);
        offered.add(GOT_IT);
        String pick = decide(new Proposal(task, situation, offered, open));
        if (!pick.equals(GOT_IT.id()) || gearHeld(open) > before) {
            return pick;
        }
        Option fallback = options.getFirst();
        if (!fallback.say().isBlank()) {
            say(fallback.say());
        }
        return fallback.id();
    }

    private Set<Lender.Kind> undecided(Set<Lender.Kind> kinds) {
        Set<Lender.Kind> open = EnumSet.noneOf(Lender.Kind.class);
        open.addAll(kinds);
        open.removeAll(decided);
        return open;
    }

    private static Set<Lender.Kind> kinds(Set<Material> items) {
        Set<Lender.Kind> kinds = EnumSet.noneOf(Lender.Kind.class);
        items.forEach(item -> Lender.kindOf(item).ifPresent(kinds::add));
        return kinds;
    }

    private int gearHeld(Set<Lender.Kind> kinds) {
        return body.main().call(this::inventory).entrySet().stream()
            .filter(item -> Lender.kindOf(item.getKey()).filter(kinds::contains).isPresent())
            .mapToInt(Map.Entry::getValue).sum();
    }

    /**
     * Puts {@code goal}, planned from what is held now, behind the packing still
     * to do. Packing makes its own tools on the way, which the old plan would
     * make again.
     */
    private void replanBehindPacking(Task task, List<Step> goal) {
        List<Step> steps = new ArrayList<>();
        List<Job> stillPacking = unfinished(task.id()).stream().filter(job -> packingJobs.contains(job.id())).toList();
        stillPacking.forEach(job -> steps.add(job.step()));
        steps.addAll(goal);
        adopt(task.id(), task.avoid(), steps);
        unfinished(task.id()).stream().limit(stillPacking.size()).forEach(job -> packingJobs.add(job.id()));
    }

    private List<Job> unfinished(long taskId) {
        return board.jobs(taskId).stream()
            .filter(job -> job.status() == Job.Status.OPEN || job.status() == Job.Status.ACTIVE)
            .toList();
    }

    /**
     * A better pickaxe, sword, or shield, when what is already held makes one
     * without a trip: a faster tool finishes sooner and a better weapon ends
     * fights sooner. Never from what the rest of the task still needs, and
     * never from diamonds, which go to the goal. Once per job.
     */
    private boolean upgrade(Task task, Job job) {
        if (!inTheWorld(job.step()) || !upgraded.add(job.id())) {
            return false;
        }
        if (task.goal() == Material.STONE_PICKAXE) {
            return false;
        }
        if (inspector.have(task.goalItems()) < task.count()
            && unfinished(task.id()).stream().anyMatch(other -> other.step() instanceof Step.Craft craft
                && craft.output().members().stream().anyMatch(task.goalItems()::contains))) {
            return false;
        }
        if (task.goal() == Material.IRON_PICKAXE || task.goal() == Material.IRON_INGOT
                || task.goal() == Material.SHIELD) {
            Map<Material, Integer> held = body.main().call(this::inventory);
            if (held.getOrDefault(Material.IRON_INGOT, 0) == 0
                && held.getOrDefault(Material.IRON_PICKAXE, 0) == 0
                && held.getOrDefault(Material.RAW_IRON, 0) == 0
                && held.getOrDefault(Material.DIAMOND, 0) == 0) {
                return false;
            }
        }
        if (task.goal() == Material.DIAMOND) {
            Map<Material, Integer> held = body.main().call(this::inventory);
            if (held.getOrDefault(Material.IRON_INGOT, 0) == 0
                && held.getOrDefault(Material.IRON_PICKAXE, 0) == 0
                && held.getOrDefault(Material.RAW_IRON, 0) == 0
                && held.getOrDefault(Material.DIAMOND, 0) == 0) {
                return false;
            }
        }
        Set<Material> needed = planItems(task.id());
        needed.addAll(task.goalItems().members());
        Map<Material, Integer> held = body.main().call(this::inventory);
        List<Step> steps = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (List<Material> ladder : UPGRADES) {
            int have = best(ladder, held);
            for (int rung = 0; rung < have; rung++) {
                Material better = ladder.get(rung);
                if (NEVER_MADE.contains(better)
                    || UPGRADE_FROM.getOrDefault(better, Set.of()).stream().anyMatch(needed::contains)) {
                    continue;
                }
                List<Step> some = provision(ItemSet.of(better), 1);
                if (some != null && some.stream().noneMatch(Foreman::inTheWorld)) {
                    steps.addAll(some);
                    names.add(ItemSet.key(better).replace('_', ' '));
                    break;
                }
            }
        }
        if (steps.isEmpty()) {
            return false;
        }
        String better = "a " + String.join(" and a ", names);
        if (decide(new Proposal(task, "I have what it takes for " + better + " without a trip.", List.of(
                new Option("make", "make " + (names.size() == 1 ? "it" : "them") + " first",
                    "I have what it takes for " + better + ", so I'll make " + (names.size() == 1 ? "it" : "them")
                        + " first. Better gear finishes sooner."),
                new Option("skip", "skip it and keep working", "")))).equals("skip")) {
            return false;
        }
        board.addAllFront(task.id(), steps);
        return true;
    }

    /**
     * A big log job with no axe: ask for one, chop by hand while waiting, and
     * make one, stone if what is held already makes it, once none has come.
     * Asked once per task.
     */
    private boolean axe(Task task, Job job) {
        if (task.goal() == Material.STONE_PICKAXE) {
            return false;
        }
        boolean bigLogJob = job.step() instanceof Step.Gather gather && gather.count() >= AXE_WORTH
            && gather.blocks().stream().anyMatch(Tag.LOGS::isTagged);
        if (!bigLogJob || axeDecided || inspector.have(AXES) > 0) {
            crew.retreat().await(null);
            return false;
        }
        if (axeBy == null) {
            axeBy = Instant.now().plus(AXE_WAIT);
            say("I don't have an axe. Toss me one if you have one, or I'll make one in "
                + AXE_WAIT.toSeconds() + " seconds.");
        }
        if (Instant.now().isBefore(axeBy)) {
            crew.retreat().await(new Retreat.Due(AXES, axeBy));
            return false;
        }
        crew.retreat().await(null);
        axeDecided = true;
        List<Step> stone = provision(ItemSet.of(Material.STONE_AXE), 1);
        Material axe = stone != null && stone.stream().noneMatch(Foreman::inTheWorld)
            ? Material.STONE_AXE : Material.WOODEN_AXE;
        return prepend(task, ItemSet.of(axe), 1, "No axe came, so I'll make a "
            + ItemSet.key(axe).replace('_', ' ') + ".");
    }

    /** The rung of the best item held, counted from the top; the ladder's length when none is held. */
    private static int best(List<Material> ladder, Map<Material, Integer> held) {
        for (int rung = 0; rung < ladder.size(); rung++) {
            if (held.getOrDefault(ladder.get(rung), 0) > 0) {
                return rung;
            }
        }
        return ladder.size();
    }

    /**
     * Once per job: food, blocks, and gear before a trip the knowledge says is
     * dangerous, as much as a trip after that many of the thing takes, so it
     * does not have to come back up for more halfway.
     */
    /** Missions whose only goal is reaching depth should not trigger full ore-trip packing. */
    boolean missionDepthOnly(Task task) {
        Long missionId = task.missionId();
        if (missionId == null) {
            return false;
        }
        return missions.mission(missionId).map(Mission::plan).map(MissionDepthRules::depthOnly).orElse(false);
    }

    private boolean supply(Task task, Job job) {
        if (missionDepthOnly(task)) {
            return false;
        }
        if (job.step() instanceof Step.Craft || job.step() instanceof Step.Smelt) {
            return false;
        }
        if (task.goal() == Material.IRON_INGOT && job.step() instanceof Step.Smelt) {
            return false;
        }
        if (ItemSet.key(task.goal()).equals("diamond")
            && body.main().call(() -> body.player().getLocation().getY() < 32)) {
            return false;
        }
        if (!inTheWorld(job.step()) || !supplied.add(job.id())) {
            return false;
        }
        boolean packing = packed.add(task.id());
        List<Tutor.Trip> later = new ArrayList<>();
        for (Job other : board.jobs(task.id())) {
            if (other.status() != Job.Status.DONE && other.id() != job.id() && inTheWorld(other.step())) {
                later.add(trip(other.step()));
            }
        }
        List<Step> steps = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> needs = new ArrayList<>();
        Set<Lender.Kind> gear = EnumSet.noneOf(Lender.Kind.class);
        Tutor.Trip thisTrip = trip(job.step());
        for (Tutor.Shortfall shortfall : tutor.missingSupplies(thisTrip, later, packing,
                body.main().call(this::inventory))) {
            ItemSet items = ItemSet.of(shortfall.items());
            if (TripSupplyRules.skipIronTripShortfall(task.goal(), thisTrip.subject(), items, shortfall,
                inspector.have(PICKAXES),
                inspector.have(ItemSet.of(Material.FURNACE)),
                stoneOrBetterPickHeld())) {
                continue;
            }
            if (TripSupplyRules.skipCobbleTripShortfall(thisTrip.subject(), items, stoneOrBetterPickHeld())) {
                continue;
            }
            if (TripSupplyRules.skipEdibleGoalTripShortfall(task.goal(), items)) {
                continue;
            }
            if (task.goal() == Material.STONE_PICKAXE && items.members().stream().anyMatch(Tag.ITEMS_AXES::isTagged)) {
                continue;
            }
            needs.add(shortfall.count() + " " + items.name());
            gear.addAll(kinds(items.members()));
            List<Step> some = provision(items, shortfall.count());
            if (some != null && (!shortfall.optional() || some.stream().noneMatch(Foreman::inTheWorld))) {
                steps.addAll(some);
                names.add(shortfall.count() + " " + items.name());
            }
        }
        if (steps.isEmpty() && undecided(gear).isEmpty()) {
            return false;
        }
        Option skip = new Option("skip", "go without them", "");
        List<Option> options = steps.isEmpty() ? List.of(skip) : List.of(new Option("pack", "get them first",
            "Before I " + job.step().describe() + ", I'll make sure I have " + String.join(", ", names) + "."), skip);
        String pick = decideGear(task, "Before I " + job.step().describe() + ", a trip like it needs "
            + String.join(", ", needs) + ", which I don't carry yet.", options, gear);
        if (pick.equals(GOT_IT.id())) {
            supplied.remove(job.id());
            return true;
        }
        if (!pick.equals("pack")) {
            return false;
        }
        board.addAllFront(task.id(), steps);
        board.jobs(task.id()).stream()
            .filter(queued -> queued.status() == Job.Status.OPEN || queued.status() == Job.Status.ACTIVE)
            .limit(steps.size())
            .forEach(queued -> packingJobs.add(queued.id()));
        return true;
    }

    private Tutor.Trip trip(Step step) {
        int amount = switch (step) {
            case Step.Gather gather -> gather.count();
            case Step.Hunt hunt -> hunt.count();
            default -> 1;
        };
        return new Tutor.Trip(crew.prospector().subject(step), amount);
    }

    /** The worn tool may be spent on making its own replacement. */
    private void replacingTool(boolean replacing) {
        replacingTool = replacing;
        crew.retreat().spendLastTool(replacing);
    }

    private Material wornTool(Job job) {
        return switch (job.step()) {
            case Step.Gather gather -> crew.gatherer().replacementFor(gather.blocks());
            case Step.Hunt hunt -> crew.retreat().wornTool(stack -> Tag.ITEMS_SWORDS.isTagged(stack.getType()));
            default -> null;
        };
    }

    private boolean hasWeapon() {
        return body.main().call(() -> Hands.count(body.player(), WEAPONS) > 0);
    }

    /** Up top, where food and logs are: a new plan packs for its trips again, since the last packing may have failed. */
    private boolean underOpenSky() {
        return body.main().call(() -> {
            Player player = body.player();
            return player != null && player.getLocation().getBlock().getLightFromSky() >= OPEN_SKY;
        });
    }

    private int held(Material item) {
        return body.main().call(() -> Hands.count(body.player(), ItemSet.of(item)));
    }

    /** Puts a rule to the gate, says the line for what was picked, and returns its id. */
    private String decide(Proposal proposal) {
        Gate.Choice choice = gate.decide(proposal);
        Option option = proposal.option(choice.option());
        String line = option.id().equals(choice.option()) && choice.say() != null ? choice.say() : option.say();
        if (!line.isBlank()) {
            say(line);
        }
        db.log(proposal.task().id(), "decided", proposal.situation() + " -> " + option.label());
        return option.id();
    }

    /**
     * Iron gear before bulk surface cobble when both are queued — iron trips
     * produce cobble while descending.
     */
    private boolean deferBulkCobbleForIron(Task task, Job job) {
        if (!(job.step() instanceof Step.Gather gather)) {
            return false;
        }
        if (!IronBeforeBulkCobblePolicy.isBulkMissionCobbleGather(job.step(), gather.count())) {
            return false;
        }
        if (!ironPrepReadyForSmelt(task)) {
            return false;
        }
        Optional<Job> ironJob = board.jobs(task.id()).stream()
            .filter(j -> j.status() != Job.Status.DONE && j.status() != Job.Status.BLOCKED)
            .filter(j -> IronBeforeBulkCobblePolicy.isIronPipelineStep(j.step()))
            .filter(j -> IronBeforeBulkCobblePolicy.shouldPromoteIronBeforeBulkCobble(job.position(), j.position()))
            .min(Comparator.comparingInt(Job::position));
        if (ironJob.isEmpty()) {
            return false;
        }
        board.promoteToFront(task.id(), ironJob.get().id());
        say("I'll gather iron before more surface cobble — mining iron yields cobble underground.");
        return true;
    }

    private boolean ironPrepReadyForSmelt(Task task) {
        boolean stoneOrIronPick = inspector.have(ItemSet.of(Material.STONE_PICKAXE)) >= 1
            || inspector.have(ItemSet.of(Material.IRON_PICKAXE)) >= 1;
        if (!stoneOrIronPick && inspector.have(ItemSet.of(Material.COBBLESTONE)) < CobbleGatherStaging.STONE_PICK_COBBLE) {
            return false;
        }
        boolean needsFurnaceCobble = board.jobs(task.id()).stream()
            .filter(j -> j.status() != Job.Status.DONE)
            .anyMatch(j -> j.step() instanceof Step.Craft craft && craft.output().contains(Material.FURNACE));
        if (needsFurnaceCobble
            && inspector.have(ItemSet.of(Material.COBBLESTONE)) < CobbleGatherStaging.FURNACE_COBBLE) {
            return false;
        }
        return true;
    }

    /**
     * Starter-kit plans sometimes hunt beef before bulk cobble; mine and tool
     * stages still open on the board must finish first.
     */
    private boolean deferBeefUntilMiningReady(Task task, Job job) {
        if (!(job.step() instanceof Step.Hunt hunt)) {
            return false;
        }
        if (!hunt.item().contains(Material.BEEF) && !hunt.item().contains(Material.COOKED_BEEF)) {
            return false;
        }
        int cobbleGoal = pendingGatherCount(task, Material.COBBLESTONE);
        int haveCobble = inspector.have(ItemSet.of(Material.COBBLESTONE));
        if (cobbleGoal >= 12 && haveCobble < cobbleGoal) {
            return prepend(task, ItemSet.of(Material.COBBLESTONE), cobbleGoal,
                "I'll gather cobblestone before hunting beef.");
        }
        boolean needsStonePick = inspector.have(ItemSet.of(Material.STONE_PICKAXE)) < 1
            && inspector.have(ItemSet.of(Material.IRON_PICKAXE)) < 1;
        if (needsStonePick && haveCobble >= 3) {
            return prepend(task, ItemSet.of(Material.STONE_PICKAXE), 1,
                "I'll make a stone pickaxe before hunting beef.");
        }
        return false;
    }

    private int pendingGatherCount(Task task, Material material) {
        return board.jobs(task.id()).stream()
            .filter(j -> j.status() != Job.Status.DONE)
            .filter(j -> j.step() instanceof Step.Gather gather && gather.item().contains(material))
            .mapToInt(j -> ((Step.Gather) j.step()).count())
            .max().orElse(0);
    }

    /** Queues the steps for {@code items}, without the final hand-over. */
    private boolean prepend(Task task, ItemSet items, int count, String because) {
        List<Step> steps = provision(items, count);
        if (steps == null) {
            return false;
        }
        say(because);
        board.addAllFront(task.id(), steps);
        return true;
    }

    private List<Step> provision(ItemSet items, int count) {
        try {
            Map<Material, Integer> held = body.main().call(this::inventory);
            List<Step> steps = new ArrayList<>(planner.plan(items, count, held, Set.of()));
            steps.removeIf(step -> step instanceof Step.Deliver);
            steps.removeIf(step -> ForemanKitPolicy.redundantProvisionStep(step, held));
            return steps.isEmpty() ? null : steps;
        } catch (Planner.Unplannable e) {
            return null;
        }
    }

    private void work(long taskId) {
        crew.prospector().orders(board.task(taskId).orElseThrow().search());
        while (true) {
            Task task = board.task(taskId).orElseThrow();
            if (task.status() != Task.Status.ACTIVE) {
                return;
            }
            if (inspector.have(task.goalItems()) >= task.count()) {
                finish(taskId, Task.Status.DONE, null);
                return;
            }
            Optional<Job> next = board.next(taskId);
            if (next.isEmpty()) {
                if (inspector.have(task.goalItems()) >= task.count()) {
                    finish(taskId, Task.Status.DONE, null);
                } else {
                    finish(taskId, Task.Status.BLOCKED, "finished the plan but only have "
                        + inspector.have(task.goalItems()) + " of " + task.describe());
                }
                return;
            }
            Job job = next.get();
            applyPlanRouteReserve(taskId);
            crew.retreat().keep(planItems(taskId));
            if (job.baseline() != null && inspector.done(job)) {
                completed(task, job);
                continue;
            }
            if (prepare(task, job)) {
                continue;
            }
            if (job.baseline() == null) {
                job = board.activate(job, inspector.baseline(job.step()));
            }
            try {
                run(task, job);
                if (inspector.done(job) || goalHeld(task)) {
                    completed(task, job);
                    continue;
                }
                if (!failed(task, job, "the work ran but the inventory doesn't show it", false)) {
                    return;
                }
            } catch (Retreat.Needed needed) {
                if (!onNeed(task, needed)) {
                    return;
                }
            } catch (ActionFailed failure) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new Cancelled();
                }
                if (!failed(task, job, failure.getMessage(), failure instanceof Prospector.Dry)) {
                    return;
                }
            }
        }
    }

    /**
     * Called when a scan of the current step finds nothing. A village's crops
     * are taken in code. An iron golem is a question, and only when the fight
     * is one the body would win. Either way the step then carries on.
     */
    public void glance() {
        Optional<Task> active = board.current().filter(task -> task.status() == Task.Status.ACTIVE);
        if (active.isEmpty()) {
            return;
        }
        Task task = active.get();
        Optional<Job> next = board.next(task.id());
        if (next.isEmpty()) {
            return;
        }
        Job job = next.get();
        Optional<Notices.Spot> spot = tutor.notice(needs(task, job), job.step());
        if (spot.isEmpty()) {
            return;
        }
        switch (spot.get()) {
            case Notices.Spot.Ask ask -> judge(task, ask);
            case Notices.Spot.Act act -> {
                tutor.settle(act.offer());
                say(act.say());
                db.log(task.id(), "detour", act.say());
                take(task, act);
            }
        }
    }

    /** The model says yes or no. A no is for this task only. A yes that pays off is kept. */
    private void judge(Task task, Notices.Spot.Ask ask) {
        tutor.settle(ask.offer());
        board.countModelCall(task.id());
        Optional<Advisor.Choice> choice = tutor.consider(ask.card());
        if (choice.isEmpty() || !choice.get().take()) {
            String note = choice.map(Advisor.Choice::note).orElse("leaving it");
            db.log(task.id(), "detour", ask.offer() + ": no, " + note);
            choice.ifPresent(answer -> say(answer.note()));
            return;
        }
        Advisor.Choice yes = choice.get();
        say(yes.note());
        db.log(task.id(), "detour", ask.offer() + ": " + yes.note());
        int before = held(ask.step());
        take(task, new Notices.Spot.Act(ask.offer(), ask.step(), yes.note(), false));
        if (held(ask.step()) > before) {
            tutor.kept(ask.offer(), yes.note());
        }
    }

    /** Performs the detour. A remembered take that finds nothing is forgotten after two such misses. */
    private void take(Task task, Notices.Spot.Act act) {
        int before = held(act.step());
        try {
            switch (act.step()) {
                case Step.Gather gather -> crew.gatherer().gatherNear(gather, tutor.nearest(act.offer()).orElse(null));
                case Step.Hunt hunt -> crew.gatherer().huntInSight(hunt);
                default -> {
                }
            }
        } catch (ActionFailed failure) {
            if (Thread.currentThread().isInterrupted()) {
                throw new Cancelled();
            }
            db.log(task.id(), "detour", act.offer() + " didn't work: " + failure.getMessage());
        }
        if (act.remembered() && held(act.step()) <= before) {
            tutor.forgot(act.offer());
        }
        if (act.offer().equals("village")) {
            bake(task);
        }
    }

    /** Wheat from a village field becomes bread, which the pack can eat. One craft, then on. */
    private void bake(Task task) {
        int loaves = held(Material.WHEAT) / 3;
        if (loaves < 1) {
            return;
        }
        String recipe = body.main().call(this::breadRecipe);
        if (recipe == null) {
            return;
        }
        long id = board.addFront(task.id(), new Step.Craft(ItemSet.of(Material.BREAD), List.of(recipe), loaves, 1));
        detours.add(id);
        say("I'll bake that wheat into bread.");
    }

    /** A recipe key for bread, or null when this server has none. Main thread. */
    private String breadRecipe() {
        Iterator<Recipe> recipes = Bukkit.recipeIterator();
        while (recipes.hasNext()) {
            Recipe recipe = recipes.next();
            if (recipe.getResult().getType() == Material.BREAD && recipe instanceof Keyed keyed) {
                return keyed.getKey().toString();
            }
        }
        return null;
    }

    /**
     * What the task still wants, as item ids plus {@code food} when the pack is
     * thin or the bar is low. Supplies for the step in progress count: a deep
     * trip that has not packed meat yet wants food even with a full bar.
     */
    private Set<String> needs(Task task, Job job) {
        Set<String> needs = new LinkedHashSet<>();
        needs.add(ItemSet.key(task.goal()));
        String subject = crew.prospector().subject(job.step());
        int amount = switch (job.step()) {
            case Step.Gather gather -> gather.count();
            case Step.Hunt hunt -> hunt.count();
            default -> task.count();
        };
        Map<Material, Integer> heldNow = body.main().call(this::inventory);
        if (subject != null) {
            for (Tutor.Shortfall shortfall : tutor.missingSupplies(subject, amount, heldNow)) {
                shortfall.items().forEach(item -> needs.add(ItemSet.key(item)));
                if (shortfall.items().stream().anyMatch(Food::edible)) {
                    needs.add("food");
                }
            }
        }
        if (body.main().call(() -> shouldHuntForMeal(task))) {
            needs.add("food");
        }
        return needs;
    }

    /**
     * When the goal is already craftable from what the kit handed over, plan crafts
     * only (bread from wheat, ender eyes from pearls and blaze powder).
     */
    private boolean craftGoalFromStock(long taskId) {
        Task task = board.task(taskId).orElseThrow();
        Material goal = task.goal();
        int have = inspector.have(task.goalItems());
        if (have >= task.count()) {
            finish(taskId, Task.Status.DONE, null);
            return true;
        }
        if (goal == Material.BREAD) {
            int wheat = held(Material.WHEAT);
            if (wheat >= task.count() * 3) {
                String recipe = body.main().call(this::breadRecipe);
                if (recipe != null) {
                    int times = task.count() - have;
                    List<Step> steps = List.of(new Step.Craft(ItemSet.of(Material.BREAD), List.of(recipe), times, 1));
                    adopt(taskId, Set.of(), steps);
                    return false;
                }
            }
        }
        if (goal == Material.ENDER_EYE) {
            int pearls = held(Material.ENDER_PEARL);
            int powder = held(Material.BLAZE_POWDER);
            int missing = task.count() - have;
            if (pearls >= missing && powder >= missing) {
                adopt(taskId, Set.of(), List.of(new Step.Craft(ItemSet.of(Material.ENDER_EYE),
                    List.of("minecraft:ender_eye"), missing, 1)));
                return false;
            }
        }
        if (goal == Material.ENDER_PEARL) {
            int missing = task.count() - have;
            int gold = held(Material.GOLD_INGOT);
            if (gold >= missing) {
                adopt(taskId, Set.of(), List.of(new Step.Hunt(ItemSet.of(Material.ENDER_PEARL),
                    Set.of(EntityType.PIGLIN), missing)));
                return false;
            }
        }
        return false;
    }

    /** True when the mission task should follow eyes instead of early-game packing or food detours. */
    private boolean enderMissionReady(Task task) {
        if (task.missionId() == null || inspector.have(ItemSet.of(Material.ENDER_EYE)) < 4) {
            return false;
        }
        return missions.mission(task.missionId()).map(mission -> {
            String request = mission.request().toLowerCase(Locale.ROOT);
            return request.contains("stronghold") || request.contains("portal") || request.contains("end");
        }).orElse(false);
    }

    private boolean canCraftGoalFromStock(Task task) {
        Material goal = task.goal();
        int have = inspector.have(task.goalItems());
        if (have >= task.count()) {
            return true;
        }
        if (goal == Material.BREAD) {
            return held(Material.WHEAT) >= (task.count() - have) * 3;
        }
        if (goal == Material.ENDER_EYE) {
            int missing = task.count() - have;
            return held(Material.ENDER_PEARL) >= missing && held(Material.BLAZE_POWDER) >= missing;
        }
        if (goal == Material.ENDER_PEARL) {
            int missing = task.count() - have;
            return held(Material.GOLD_INGOT) >= missing;
        }
        if (goal == Material.WHEAT || goal == Material.BREAD) {
            return held(Material.BONE_MEAL) >= 4;
        }
        return false;
    }

    private boolean onlyCraftingLeft(Task task) {
        List<Job> open = unfinished(task.id());
        return !open.isEmpty() && open.stream()
            .allMatch(job -> job.step() instanceof Step.Craft || job.step() instanceof Step.Smelt);
    }

    /** Hunt only when the bar is low and nothing edible is on hand to eat first. Main thread. */
    private boolean shouldHuntForMeal(Task task) {
        Player player = body.player();
        if (player == null) {
            return false;
        }
        Vitals vitals = Vitals.of(player);
        if (vitals.fed()) {
            return false;
        }
        if (vitals.food() >= 14 && vitals.carried() > 0) {
            return false;
        }
        if (vitals.food() >= 10 && vitals.carried() >= 4) {
            return false;
        }
        if (taskFinishingFromStock(task)) {
            return false;
        }
        if (vitals.food() >= 8 && !vitals.hurt()) {
            return false;
        }
        if (vitals.hungerDangerous()) {
            return true;
        }
        return vitals.hurt() && vitals.food() < Vitals.REGENERATES_AT && vitals.outOfFood();
    }

    private boolean taskFinishingFromStock(Task task) {
        int need = task.count() - inspector.have(task.goalItems());
        if (need <= 0) {
            return true;
        }
        try {
            List<Step> steps = planner.plan(task.goalItems(), need, body.main().call(this::inventory), Set.of());
            return !steps.isEmpty() && steps.stream()
                .allMatch(step -> step instanceof Step.Craft || step instanceof Step.Smelt);
        } catch (Planner.Unplannable ignored) {
            return canCraftGoalFromStock(task);
        }
    }

    /** How many of a step's item are held. */
    private int held(Step step) {
        return step.counted() == null ? 0 : body.main().call(() -> Hands.count(body.player(), step.counted()));
    }

    private void run(Task task, Job job) {
        int start = job.baseline();
        switch (job.step()) {
            case Step.Gather gather -> crew.gatherer().gather(gather, start + gather.count());
            case Step.Hunt hunt -> crew.gatherer().hunt(hunt, start + hunt.count());
            case Step.Grow grow -> crew.farmer().grow(grow, start + grow.count());
            case Step.Fill fill -> crew.filler().fill(fill, start + fill.count());
            case Step.Meal meal -> crew.gatherer().forage();
            case Step.Craft craft -> {
                int left = craft.times() - (inspector.have(craft.output()) - start) / craft.yield();
                if (left > 0) {
                    crew.crafter().craft(body.main().call(craft::serverRecipes), craft.output(), left).orFail();
                }
            }
            case Step.Smelt smelt -> {
                int left = start + smelt.count() - inspector.have(smelt.output());
                if (left > 0) {
                    crew.crafter().smelt(smelt.input(), smelt.output(), left).orFail();
                }
            }
            case Step.Deliver deliver -> crew.homecoming().deliver(task.owner(), task.home(), deliver.item(),
                deliver.count());
            case Step.Recover recover -> crew.homecoming().recover(recover, crew.retreat());
        }
    }

    private void completed(Task task, Job job) {
        detours.remove(job.id());
        board.complete(job);
        db.log(task.id(), "done", job.step().describe());
        if (inTheWorld(job.step())) {
            tutor.worked(crew.prospector().subject(job.step()));
            board.setAvoid(task.id(), Set.of());
        }
        switch (job.step()) {
            case Step.Deliver deliver -> {
                finish(task.id(), Task.Status.DONE, null);
                say("Here you go: " + task.describe() + ".");
            }
            case Step.Recover recover -> replan(task.id(), task.avoid());
            default -> {
                if (packingJobs.remove(job.id())
                    && unfinished(task.id()).stream().noneMatch(other -> packingJobs.contains(other.id()))) {
                    try {
                        replanBehindPacking(task, steps(task.id(), task.avoid()));
                    } catch (Planner.Unplannable unplannable) {
                        log.fine(() -> "keeping the old plan after packing: " + unplannable.getMessage());
                    }
                }
            }
        }
    }

    /** The trip needs something else first. Returns false when the task has stopped. */
    private boolean onNeed(Task task, Retreat.Needed needed) {
        db.log(task.id(), "need", needed.getMessage());
        return switch (needed.reason()) {
            case HUNGRY -> {
                if (!body.main().call(() -> shouldHuntForMeal(task))) {
                    body.main().run(() -> Reflexes.eat(body.player(), Vitals.REGENERATES_AT));
                    yield true;
                }
                if (task.owner() != null && decide(new Proposal(task, needed.getMessage() + ".", List.of(
                        new Option("meal", "hunt something to eat", needed.getMessage() + ", so I'll hunt something to eat."),
                        new Option("back", "come back to the player", "")))).equals("back")) {
                    comeBack(task, needed.getMessage().toLowerCase());
                    yield false;
                }
                board.addFront(task.id(), new Step.Meal());
                yield true;
            }
            case TOOL -> true;
            case FULL -> {
                comeBack(task, needed.getMessage());
                yield false;
            }
        };
    }

    /**
     * Records a failure and picks the next try: the same job again, a plan from
     * what is held now, or another way to get the item. A search that came up
     * {@code dry} may get advice first; advice is about where to look, so it
     * cannot help any other failure. Things lying where the helper died are left
     * once it cannot get there, and a craft or smelt that failed is planned again
     * at once, since trying it again with the same inventory fails the same way.
     * Returns false only when no plan exists at all.
     */
    private boolean failed(Task task, Job job, String problem, boolean dry) {
        if (detours.remove(job.id())) {
            board.block(job, problem);
            db.log(task.id(), "detour", job.step().describe() + ": " + problem);
            return true;
        }
        int attempts = board.fail(job, problem);
        db.log(task.id(), "failed", job.step().describe() + ": " + problem);
        if (notebook != null) {
            notebook.recordFailure(job.step().describe(), task.describe(), failureClass(problem), lessonFor(problem));
        }
        if (job.step() instanceof Step.Recover) {
            db.log(task.id(), "retry", "giving up on dropped items: " + problem);
            say("I can't get back to where I died — leaving the drops.");
            board.block(job, problem);
            board.complete(job);
            replan(task.id(), recoverAvoid(task, job));
            return true;
        }
        String subject = crew.prospector().subject(job.step());
        if (dry) {
            tutor.missed(subject);
            Optional<String> advice = tutor.consult(subject, problem, () -> board.countModelCall(task.id()));
            advice.ifPresent(note -> {
                db.log(task.id(), "lesson", subject + ": " + note);
                say("New idea: " + note);
            });
            if (advice.isPresent()) {
                return true;
            }
        }
        if (attempts >= SETTLE_AFTER) {
            body.main().sleep(SETTLE_TICKS * Math.min(attempts, 10));
        }
        Set<String> otherWay = new HashSet<>(task.avoid());
        otherWay.addAll(Planner.waysBehind(job.step()));
        if (dry && !otherWay.equals(task.avoid())) {
            try {
                List<Step> steps = steps(task.id(), otherWay);
                if (crew.sleeper().night() || steps.stream().noneMatch(Foreman::huntsMonsters)) {
                    adopt(task.id(), otherWay, steps);
                    db.log(task.id(), "retry", "another way: " + problem);
                    say("I'll get that another way.");
                    board.carryAttempts(task.id(), job.step(), attempts, problem);
                    return true;
                }
            } catch (Planner.Unplannable onlyWay) {
                // Keep looking the one way there is.
            }
        }
        if (attempts % 2 == 0 || job.step() instanceof Step.Craft || job.step() instanceof Step.Smelt) {
            db.log(task.id(), "retry", "replan from the inventory");
            if (!replan(task.id(), task.avoid())) {
                return false;
            }
            board.carryAttempts(task.id(), job.step(), attempts, problem);
            return true;
        }
        db.log(task.id(), "retry", "same job");
        return true;
    }

    /**
     * Plans the task again from what the helper is holding now. When leaving
     * some ways out makes it impossible, it plans with every way instead. Returns
     * false only if no plan exists even then.
     */
    private boolean replan(long taskId, Set<String> avoid) {
        if (underOpenSky()) {
            packed.remove(taskId);
        }
        try {
            plan(taskId, avoid);
            return true;
        } catch (Planner.Unplannable avoided) {
            try {
                plan(taskId, Set.of());
                return true;
            } catch (Planner.Unplannable none) {
                Task task = board.task(taskId).orElseThrow();
                finish(taskId, Task.Status.BLOCKED, none.getMessage());
                say("I can't get " + task.describe() + ": " + none.getMessage() + ".");
                return false;
            }
        }
    }

    /** Saves a plan that leaves out {@code avoid}. Nothing is saved when there is none. */
    private void plan(long taskId, Set<String> avoid) throws Planner.Unplannable {
        adopt(taskId, avoid, steps(taskId, avoid));
    }

    /** A mission's task leaves handing the items over to the mission. */
    private List<Step> steps(long taskId, Set<String> avoid) throws Planner.Unplannable {
        Task task = board.task(taskId).orElseThrow();
        Set<String> planningAvoid = new HashSet<>(avoid);
        if ((task.goal() == Material.WHEAT || task.goal() == Material.BREAD) && held(Material.BONE_MEAL) >= 4) {
            planningAvoid.add("hunt:bone");
        }
        List<Step> steps = planner.plan(task.goalItems(), task.count(), body.main().call(this::inventory), planningAvoid);
        steps = dropSideToolCrafts(task, steps);
        boolean skipHandover = task.missionId() != null || task.owner() == null;
        return skipHandover ? steps.stream().filter(step -> !(step instanceof Step.Deliver)).toList() : steps;
    }

    private List<Step> dropSideToolCrafts(Task task, List<Step> steps) {
        if (task.goal() != Material.STONE_PICKAXE) {
            return steps;
        }
        return steps.stream().filter(step -> {
            if (!(step instanceof Step.Craft craft)) {
                return true;
            }
            if (craft.output().contains(Material.STONE_PICKAXE)) {
                return true;
            }
            return craft.output().members().stream().noneMatch(m -> Tag.ITEMS_AXES.isTagged(m));
        }).toList();
    }

    private void adopt(long taskId, Set<String> avoid, List<Step> steps) {
        board.setAvoid(taskId, avoid);
        board.replaceUnfinished(taskId, steps);
        db.log(taskId, "plan", steps.stream().map(Step::describe).collect(Collectors.joining("; ")));
        board.task(taskId).ifPresent(task -> {
            Optional<RoutePlans.Route> route = Optional.empty();
            if (task.missionId() != null) {
                route = missions.mission(task.missionId()).flatMap(mission -> {
                    String request = mission.request().toLowerCase(java.util.Locale.ROOT);
                    if (request.contains("back to spawn") || request.contains("return home")) {
                        return routePlans.byId("diamond_return");
                    }
                    return Optional.empty();
                });
            }
            if (route.isEmpty()) {
                route = routePlans.forGoal(task.goalItems(), task.count());
            }
            route.ifPresent(r -> db.log(taskId, "route", r.logLine()));
        });
    }

    private void comeBack(Task task, String reason) {
        board.setStatus(task.id(), Task.Status.PAUSED, reason);
        say("Coming back, " + reason + ".");
        crew.homecoming().goBack(task.owner(), task.home());
        int have = inspector.have(task.goalItems());
        say("I'm back with " + have + " of " + task.describe() + ". Say resume to send me out again, or give.");
    }

    private void finish(long taskId, Task.Status status, String reason) {
        mover.setReservedPlaceMaterials(Set.of());
        crew.prospector().orders(SearchOrders.NONE);
        board.setStatus(taskId, status, reason);
        zones.endTask(taskId);
        board.task(taskId).ifPresent(results::record);
    }

    private boolean pauseActive(String reason) {
        Optional<Mission> mission = missions.current().filter(running -> running.status() == Task.Status.ACTIVE);
        mission.ifPresent(running -> missions.setStatus(running.id(), Task.Status.PAUSED, reason));
        Optional<Task> active = board.current().filter(task -> task.status() == Task.Status.ACTIVE);
        active.ifPresent(task -> board.setStatus(task.id(), Task.Status.PAUSED, reason));
        halt();
        return mission.isPresent() || active.isPresent();
    }

    /** Ends the current mission, if there is one, and says which it was. */
    private Optional<String> endMission(Task.Status status, String reason) {
        Optional<Mission> mission = missions.current();
        mission.ifPresent(ended -> missions.setStatus(ended.id(), status, reason));
        return mission.map(Mission::describe);
    }

    /** Carries on with a task, inside its mission when it has one, so the mission reads how it ends. */
    private void carryOn(Task task) {
        if (task.missionId() != null) {
            missionRunner.accept(task.missionId());
        } else {
            fetch(task.id());
        }
    }

    /** Starts new work once the previous worker has wound down. */
    private synchronized void launch(String name, Runnable work) {
        Thread previous = worker;
        if (previous != null) {
            previous.interrupt();
        }
        worker = Thread.ofVirtual().name("minegoon-" + name).start(() -> {
            try {
                if (previous != null) {
                    previous.join();
                }
                work.run();
            } catch (InterruptedException | Cancelled stopped) {
                // Replaced by newer work, paused, or stopped.
            } catch (ActionFailed | Retreat.Needed failure) {
                say("I couldn't do that: " + failure.getMessage() + ".");
            } catch (RuntimeException e) {
                log.log(Level.SEVERE, "Helper work failed", e);
                say(PlayerMessages.unexpectedFailure());
            }
        });
    }

    private synchronized void halt() {
        if (worker != null) {
            worker.interrupt();
        }
    }

    private void awaitStanding() {
        for (int tick = 0; tick < RESPAWN_WAIT_TICKS; tick++) {
            boolean standing = body.main().call(() -> body.helper().online() && !body.helper().player().isDead());
            if (standing) {
                return;
            }
            body.main().sleep(1);
        }
        throw new ActionFailed("I didn't respawn");
    }

    private Map<Material, Integer> inventory() {
        return Hands.counts(body.player());
    }

    private void applyPlanRouteReserve(long taskId) {
        Set<Material> reserved = PlanRouteReserve.fromRemainingJobs(board.jobs(taskId), planner.cookbook());
        mover.setReservedPlaceMaterials(reserved);
    }

    /** Everything the unfinished jobs make or use, so none of it is dropped as junk. */
    private Set<Material> planItems(long taskId) {
        Set<Material> items = new HashSet<>();
        for (Job job : board.jobs(taskId)) {
            if (job.status() == Job.Status.DONE) {
                continue;
            }
            if (job.step().counted() != null) {
                items.addAll(job.step().counted().members());
            }
            switch (job.step()) {
                case Step.Gather gather -> items.addAll(gather.blocks());
                case Step.Smelt smelt -> items.addAll(smelt.input().members());
                case Step.Grow grow -> items.add(grow.seed());
                case Step.Fill fill -> items.add(fill.container());
                default -> {
                }
            }
        }
        return items;
    }

    /** By day, monsters are in caves, not on the ground being searched: no easier than what came up dry. */
    private static boolean huntsMonsters(Step step) {
        return step instanceof Step.Hunt hunt && Cookbook.hostile(hunt.mobs());
    }

    /** Work out in the world rather than at a crafting table or furnace. */
    private static boolean inTheWorld(Step step) {
        return step instanceof Step.Gather || step instanceof Step.Hunt || step instanceof Step.Grow
            || step instanceof Step.Fill;
    }

    private boolean goalHeld(Task task) {
        return ForemanPolicies.goalSatisfied(inspector.have(task.goalItems()), task.count());
    }

    private Set<String> recoverAvoid(Task task, Job job) {
        Set<String> avoid = new HashSet<>(task.avoid());
        if (job.step() instanceof Step.Recover recover) {
            avoid.add(recover.x() + " " + recover.y() + " " + recover.z());
        }
        return avoid;
    }

    private String progress(Job job) {
        if (job.baseline() == null || job.step().counted() == null) {
            return job.step().describe();
        }
        int amount = switch (job.step()) {
            case Step.Gather gather -> gather.count();
            case Step.Hunt hunt -> hunt.count();
            case Step.Grow grow -> grow.count();
            case Step.Fill fill -> fill.count();
            case Step.Craft craft -> craft.times() * craft.yield();
            case Step.Smelt smelt -> smelt.count();
            case Step.Deliver deliver -> deliver.count();
            case Step.Meal meal -> 0;
            case Step.Recover recover -> 0;
        };
        int done = Math.abs(inspector.have(job.step().counted()) - job.baseline());
        return job.step().describe() + " (" + Math.min(done, amount) + "/" + amount + ")";
    }

    private String vitals() {
        return body.main().call(() -> {
            Player player = body.helper().player();
            if (player == null) {
                return "Not spawned.";
            }
            Location at = player.getLocation();
            return "Health %.0f/20, food %d/20, at %d %d %d, %s.".formatted(player.getHealth(), player.getFoodLevel(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ(), Bestiary.nearby(player, 24));
        });
    }

    private void say(String text) {
        body.helper().say(text);
    }

    private static String failureClass(String problem) {
        String lower = problem.toLowerCase();
        if (lower.contains("drown")) {
            return "drowning";
        }
        if (lower.contains("lava") || lower.contains("magma")) {
            return "lava";
        }
        if (lower.contains("stuck") || lower.contains("way out")) {
            return "stuck";
        }
        if (lower.contains("dry") || lower.contains("nothing")) {
            return "empty_search";
        }
        return "failed";
    }

    /** Lab harness: a JSON snapshot of the helper, terrain, mobs, and current job. */
    public void writeHarnessSnapshot(Path file) {
        body.main().run(() -> SnapshotExporter.write(body.helper(), board, inspector, file));
    }

    private static String lessonFor(String problem) {
        String lower = problem.toLowerCase();
        if (lower.contains("way out")) {
            return "try another route or a remembered place";
        }
        if (lower.contains("dry")) {
            return "another search move or biome";
        }
        return "";
    }
}
