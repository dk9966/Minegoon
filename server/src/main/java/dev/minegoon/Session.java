package dev.minegoon;

import dev.minegoon.actions.Body;
import dev.minegoon.agent.Conversation;
import dev.minegoon.agent.DeskTools;
import dev.minegoon.agent.DoneWhen;
import dev.minegoon.agent.FrontDesk;
import dev.minegoon.agent.GearTools;
import dev.minegoon.agent.Inbox;
import dev.minegoon.agent.MissionRunner;
import dev.minegoon.agent.SkillProgress;
import dev.minegoon.agent.MissionTools;
import dev.minegoon.agent.Questions;
import dev.minegoon.agent.Reactions;
import dev.minegoon.agent.Senses;
import dev.minegoon.agent.Steward;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.SurvivalPlace;
import dev.minegoon.trips.Builder;
import dev.minegoon.trips.CropPlot;
import dev.minegoon.trips.EntitySight;
import dev.minegoon.trips.Interactor;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Placer;
import dev.minegoon.chat.AdminCommand;
import dev.minegoon.chat.Choices;
import dev.minegoon.chat.Commands;
import dev.minegoon.chat.Effects;
import dev.minegoon.chat.Peek;
import dev.minegoon.chat.Watch;
import dev.minegoon.agent.Supervisor;
import dev.minegoon.harness.HarnessMarks;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.memory.Notebook;
import dev.minegoon.jobs.Inspector;
import dev.minegoon.jobs.JobBoard;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.actions.GuardingBoatwright;
import dev.minegoon.jobs.Shipwright;
import dev.minegoon.jobs.Tutor;
import dev.minegoon.knowledge.Knowledge;
import dev.minegoon.knowledge.Playbook;
import dev.minegoon.knowledge.RoutePlans;
import dev.minegoon.knowledge.Lessons;
import dev.minegoon.knowledge.Rulings;
import dev.minegoon.models.Advisor;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelFires;
import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.Planner;
import dev.minegoon.safety.BaseWatch;
import dev.minegoon.safety.BreakGuard;
import dev.minegoon.safety.BreakPolicy;
import dev.minegoon.safety.Zones;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.Helper;
import dev.minegoon.spawn.Nickname;
import dev.minegoon.trips.Bestiary;
import dev.minegoon.trips.Chests;
import dev.minegoon.trips.FarmBuilder;
import dev.minegoon.trips.Farmer;
import dev.minegoon.trips.Farmhand;
import dev.minegoon.trips.Fighter;
import dev.minegoon.trips.Filler;
import dev.minegoon.trips.Gatherer;
import dev.minegoon.trips.Homecoming;
import dev.minegoon.trips.Prospector;
import dev.minegoon.trips.Reflexes;
import dev.minegoon.trips.Retreat;
import dev.minegoon.trips.Sleeper;
import dev.minegoon.trips.Tunneler;
import dev.minegoon.trips.WorldTravel;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Names;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Structures;
import dev.minegoon.world.Vision;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/**
 * One helper and the objects that exist only for it. A normal server has one.
 * A lab server has one per world, so several trips share the Java process and
 * still dig separate ground.
 */
public final class Session {

    private static final double SPAR_DISTANCE = 8;
    /** How often a running task is checked for progress. */
    private static final int WATCH_TICKS = 20 * 20;
    /** A file whose presence keeps the helper out of the world across restarts. */
    private static final String AWAY = "despawned";

    /** What every helper on the server uses alike. Lessons are shared, so one helper's lesson helps all. */
    public record Shared(Settings settings, MainThread main, ModelClient router, Cookbook cookbook,
                         Knowledge knowledge, Playbook playbook, RoutePlans routePlans, Lessons lessons,
                         Rulings rulings) {
    }

    private final Plugin plugin;
    private final Shared shared;
    private final Settings settings;
    private final MainThread main;
    private final String worldName;
    /** The name in config.yml, which the game saves the helper under. It goes by its nickname. */
    private final String account;
    private final Path folder;
    private final boolean lane;
    private final List<Listener> listeners = new ArrayList<>();

    private Database db;
    private Helper helper;
    /** The server tick of the helper's last death. */
    private volatile int diedAt = Integer.MIN_VALUE;
    private Prospector prospector;
    private Mover mover;
    private Retreat retreat;
    private Fighter fighter;
    private Results results;
    private Foreman foreman;
    private Watch watch;
    private Peek peek;
    private Reflexes reflexes;
    private Notebook notebook;
    private Supervisor supervisor;
    private Commands commands;
    private FrontDesk desk;
    private Inbox inbox;
    private Questions questions;
    private AdminCommand admin;

    private Session(Plugin plugin, Shared shared, String worldName, String account, Path folder, boolean lane) {
        this.plugin = plugin;
        this.shared = shared;
        this.settings = shared.settings();
        this.main = shared.main();
        this.worldName = worldName;
        this.account = account;
        this.folder = folder;
        this.lane = lane;
    }

    public static Session open(Plugin plugin, Shared shared, String worldName, String account, boolean lane)
        throws SQLException {
        Path folder = lane
            ? plugin.getDataFolder().toPath().resolve(worldName)
            : plugin.getDataFolder().toPath();
        Session session = new Session(plugin, shared, worldName, account, folder, lane);
        session.start();
        return session;
    }

    public String worldName() {
        return worldName;
    }

    public Helper helper() {
        return helper;
    }

    public Commands commands() {
        return commands;
    }

    public FrontDesk desk() {
        return desk;
    }

    public Inbox inbox() {
        return inbox;
    }

    public Questions questions() {
        return questions;
    }

    public AdminCommand admin() {
        return admin;
    }

    public boolean online() {
        return helper != null && helper.online();
    }

    public boolean is(Player player) {
        return helper != null && helper.is(player);
    }

    public void tick() {
        if (!online()) {
            return;
        }
        helper.tick();
        reflexes.tick();
        if (supervisor != null) {
            supervisor.tick();
        }
        if (Bukkit.getCurrentTick() % WATCH_TICKS == 0) {
            Thread.ofVirtual().name("minegoon-watch").start(foreman::watch);
        }
        watch.tick();
        peek.tick();
    }

    /** Stops the helper and closes its files. The world stays loaded. */
    public void shutdown() {
        if (foreman != null) {
            foreman.shutdown();
        }
        if (peek != null) {
            peek.closeAll();
        }
        if (watch != null) {
            watch.releaseAll();
        }
        if (helper != null) {
            helper.despawn();
        }
        listeners.forEach(HandlerList::unregisterAll);
        listeners.clear();
        closeDb();
        foreman = null;
        fighter = null;
        prospector = null;
        results = null;
        helper = null;
        watch = null;
        peek = null;
        reflexes = null;
        supervisor = null;
        notebook = null;
        commands = null;
        desk = null;
        questions = null;
        admin = null;
    }

    /** Brings the helper back where it left, holding what it held, and it picks up work it was in the middle of. */
    public void spawn(CommandSender sender) {
        if (online()) {
            sender.sendMessage(helper.name() + " is already in the world.");
            return;
        }
        stayAway(false);
        arrive();
        sender.sendMessage(helper.name() + " is back in the world.");
    }

    /**
     * Takes the helper out of the world, so the server no longer counts it as a
     * player, and keeps it out across restarts until it is spawned again. Its
     * work waits, the way it does over a restart.
     */
    public void despawn(CommandSender sender) {
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        foreman.shutdown();
        peek.closeAll();
        watch.releaseAll();
        helper.say("Bye for now.");
        helper.despawn();
        stayAway(true);
        sender.sendMessage(helper.name() + " left the world. /minegoon spawn brings it back.");
    }

    /**
     * Practice reset for one lane: empty hands, spawn, morning, and optionally
     * no mobs already standing around. The world itself is replaced separately.
     */
    /** Lab harness: writes harness-snapshot.json in this lane's plugin folder. */
    public void harnessSnapshot(CommandSender sender) {
        if (!settings.lab()) {
            sender.sendMessage("Snapshots only work on the practice server (lab: true in config.yml).");
            return;
        }
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        Path file = folder.resolve("harness-snapshot.json");
        foreman.writeHarnessSnapshot(file);
        sender.sendMessage("Wrote " + file.getFileName() + " for " + helper.name() + ".");
    }

    /** Lab harness: run a structural check and emit {@code [harness] check:<id>} on success. */
    public void harnessVerify(CommandSender sender, String checkId) {
        if (!settings.lab()) {
            sender.sendMessage("Harness verify only works on the practice server (lab: true in config.yml).");
            return;
        }
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        Path spec = folder.resolve("trip-setup.json");
        org.bukkit.Location anchor = dev.minegoon.harness.HarnessAnchor.resolve(helper.player(), spec);
        java.util.List<String> errors = dev.minegoon.harness.HarnessVerifier.run(helper, checkId, anchor);
        if (errors.isEmpty()) {
            sender.sendMessage("Harness check OK: " + checkId);
        } else {
            sender.sendMessage("Harness check failed: " + String.join("; ", errors));
        }
    }

    /** Stops work on this lane, with a reason recorded in results (harness timeouts, player stop, etc.). */
    public void haltTrip(CommandSender sender, String reason) {
        foreman.stop(reason);
        sender.sendMessage("Stopped.");
    }

    /** Starts a mission directly (lab harness), bypassing the front desk. */
    public void mission(CommandSender sender, String request) {
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        if (request == null || request.isBlank()) {
            sender.sendMessage("Usage: /minegoon mission <request>");
            return;
        }
        Location home = settings.lab() ? helper.spawnPoint() : helper.player().getLocation();
        foreman.undertake(null, "Console", home, request.trim());
        sender.sendMessage("Mission: " + request.trim());
    }

    /** Lab harness: apply trip-setup.json in this lane folder and verify; writes trip-setup-result.json. */
    public void tripSetup(CommandSender sender) {
        if (!settings.lab()) {
            sender.sendMessage("Trip setup only works on the practice server (lab: true in config.yml).");
            return;
        }
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        Path spec = folder.resolve("trip-setup.json");
        Path result = folder.resolve("trip-setup-result.json");
        if (!Files.exists(spec)) {
            sender.sendMessage("Missing " + spec.getFileName() + " in " + folder + ".");
            return;
        }
        dev.minegoon.harness.TripSetup.Result outcome = dev.minegoon.harness.TripSetup.applyAndVerify(
            main, helper, prospector, foreman, spec, result);
        if (outcome.ok()) {
            sender.sendMessage("Trip setup OK for " + helper.name() + ".");
        } else {
            sender.sendMessage("Trip setup failed: " + String.join("; ", outcome.errors()));
        }
    }

    public void prepare(CommandSender sender, boolean clearMobs) {
        if (!settings.lab()) {
            sender.sendMessage("Reset only works on the practice server (lab: true in config.yml).");
            return;
        }
        foreman.stop();
        helper.reset();
        helper.morning();
        prospector.forget();
        if (clearMobs) {
            helper.clearMobs();
        }
        sender.sendMessage("Helper reset to spawn.");
    }

    /**
     * Practice fight: puts {@code count} of a monster a short walk away, angry
     * at the helper and safe from daylight, and fights them one by one. Each fight
     * goes to results.jsonl.
     */
    public void spar(CommandSender sender, String mob, int count) {
        if (!settings.lab()) {
            sender.sendMessage("Spar only works on the practice server (lab: true in config.yml).");
            return;
        }
        if (!online()) {
            sender.sendMessage(helper.name() + " is not in the world.");
            return;
        }
        NamespacedKey key = NamespacedKey.fromString(mob);
        EntityType type = key == null ? null
            : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENTITY_TYPE).get(key);
        if (type == null || type.getEntityClass() == null || !Monster.class.isAssignableFrom(type.getEntityClass())) {
            sender.sendMessage("Not a monster: " + mob);
            return;
        }
        Player player = helper.player();
        List<UUID> opponents = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * i / count;
            Location at = player.getLocation().add(SPAR_DISTANCE * Math.cos(angle), 0, SPAR_DISTANCE * Math.sin(angle));
            at.setY(at.getWorld().getHighestBlockYAt(at) + 1);
            Monster monster = (Monster) at.getWorld().spawnEntity(at, type);
            switch (monster) {
                case Zombie zombie -> zombie.setShouldBurnInDay(false);
                case AbstractSkeleton skeleton -> skeleton.setShouldBurnInDay(false);
                default -> {
                }
            }
            monster.setTarget(player);
            opponents.add(monster.getUniqueId());
        }
        foreman.spar(opponents, results::spar);
        sender.sendMessage("Sparring " + count + " " + type.getKey().getKey() + ".");
    }

    /** Practice walk: goes to a block, or the surface, by its own route. How it went goes to results.jsonl. */
    public void go(CommandSender sender, int x, Integer y, int z) {
        if (!settings.lab() || !online()) {
            sender.sendMessage("Goto only works on the practice server, with the helper in the world.");
            return;
        }
        World world = helper.player().getWorld();
        Pos target = new Pos(x, y != null ? y : world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1, z);
        Goal goal = y != null ? Goal.near(target, 1.5) : Goal.column(target, 1.5);
        foreman.drill("goto", () -> {
            Pos from = mover.feet();
            int began = Bukkit.getCurrentTick();
            double blocks = Math.hypot(target.x() - from.x(), target.z() - from.z());
            boolean reached = false;
            try {
                reached = mover.walk(goal, retreat);
            } finally {
                // A stopped walk leaves the thread interrupted, which would also stop the write.
                Thread.interrupted();
                boolean died = diedAt >= began;
                String end = died ? null : mover.feet().toString();
                int ended = died ? diedAt : Bukkit.getCurrentTick();
                results.trek(new Results.Trek(reached, died, from.toString(), target.toString(), end, blocks,
                    ended - began));
            }
        });
        sender.sendMessage("Going to " + target + ".");
    }

    /** Drops this lane's world so its folder can be replaced. Not used for the main world. */
    public void unload(CommandSender sender) {
        if (!lane) {
            sender.sendMessage("Could not unload " + worldName + ".");
            return;
        }
        shutdown();
        World world = Bukkit.getWorld(worldName);
        if (world != null && !Bukkit.unloadWorld(world, false)) {
            sender.sendMessage("Could not unload " + worldName + ".");
            return;
        }
        deleteState();
        sender.sendMessage("Unloaded " + worldName + ".");
    }

    /** Loads this lane's world folder and puts the helper back at spawn. */
    public void load(CommandSender sender) {
        if (!lane) {
            sender.sendMessage("Could not load " + worldName + ".");
            return;
        }
        if (Bukkit.getWorld(worldName) == null) {
            if (!saved(worldName)) {
                sender.sendMessage("World folder " + worldName + " is missing.");
                return;
            }
            World world = Bukkit.createWorld(WorldCreator.name(worldName));
            if (world == null) {
                sender.sendMessage("Could not load " + worldName + ".");
                return;
            }
        }
        if (helper != null) {
            sender.sendMessage("Loaded " + worldName + ".");
            return;
        }
        try {
            start();
        } catch (SQLException e) {
            sender.sendMessage("Could not load " + worldName + ".");
            plugin.getLogger().warning("Could not reopen " + worldName + ": " + e.getMessage());
            return;
        }
        helper.morning();
        sender.sendMessage("Loaded " + worldName + ".");
    }

    private void start() throws SQLException {
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            throw new SQLException("Could not create " + folder, e);
        }
        db = new Database(folder.resolve("minegoon.db"));
        Zones zones = new Zones(db);
        BreakPolicy policy = new BreakPolicy(db, zones);
        helper = new Helper(plugin, new Nickname(db, account), settings.nicknames(), worldName);
        Body body = new Body(main, helper, policy);

        Logger log = plugin.getLogger();
        Knowledge knowledge = shared.knowledge();
        Miner miner = new Miner(body);
        Placer placer = new Placer(body);
        SurvivalPlace survivalPlace = new SurvivalPlace(body);
        mover = new Mover(body, miner, placer);
        Pickup pickup = new Pickup(body, mover);
        Vision vision = new Vision(main, helper::player, FakePlayer.VIEW_CHUNKS * 16);
        Structures structures = new Structures(vision, knowledge.structures(), folder.resolve("structures.json"), log);
        Tunneler tunneler = new Tunneler(body, mover, vision);
        mover.setTunneler(tunneler);
        Crafter crafter = new Crafter(body, miner, placer, pickup, mover);
        tunneler.setCrafter(crafter);
        mover.setCrafter(crafter);
        prospector = new Prospector(knowledge, shared.lessons(), mover, vision, structures, tunneler, helper::name, log);
        fighter = new Fighter(body, mover);
        retreat = new Retreat(main, helper, fighter);
        Gatherer gatherer = new Gatherer(body, mover, miner, pickup, retreat, vision, prospector, tunneler, fighter,
            crafter);
        mover.craftBoatsWith(new GuardingBoatwright(
            new Shipwright(body, new Planner(shared.cookbook()), crafter), mover::forbidBoatCrossing));
        SkillProgress skillProgress = new SkillProgress();
        Homecoming homecoming = new Homecoming(body, mover, tunneler, miner, pickup, fighter, retreat.homeward());
        homecoming.attachSkillProgress(skillProgress);
        Foreman.Crew crew = new Foreman.Crew(
            gatherer,
            crafter,
            homecoming,
            retreat,
            new Farmer(body, mover, miner, pickup, retreat, vision, prospector),
            new Farmhand(body, mover, pickup, retreat),
            new Filler(body, mover, retreat, vision, prospector),
            new Sleeper(body, miner, pickup),
            fighter,
            prospector,
            new FarmBuilder(body, mover, placer));
        results = new Results(folder.resolve("results.jsonl"));
        ModelFires fires = new ModelFires(results::modelFire, log);
        Tutor tutor = new Tutor(knowledge, shared.lessons(),
            new Advisor(shared.router(), settings.adviceModel(), log, fires), vision, structures, main,
            helper::player, Names::biome, log, shared.rulings(), zones);

        MissionBoard missions = new MissionBoard(db, results::record);
        JobBoard board = new JobBoard(db);
        Inspector inspector = new Inspector(main, helper);
        Senses senses = new Senses(main, helper, vision, structures, crew.sleeper(), policy);
        inbox = new Inbox(helper::say);
        Conversation conversation = new Conversation();
        helper.onSay(text -> conversation.said(helper.name(), text));
        Reactions reactions = new Reactions(shared.router(), settings.reactModel(), helper::names, fires,
            helper::say, log);
        GearTools gear = new GearTools(body, crew.homecoming(), pickup, new Chests(body, mover), retreat.homeward());
        Steward steward = new Steward(shared.router(), settings.agent().deskModel(), missions, board, inbox,
            reactions, senses::player, List.of(senses.inventoryTool(), senses.lookAroundTool()), gear.all(),
            senses::state, fires, log, helper::name);
        notebook = new Notebook(db);
        structures.whenSighting((world, sighting) -> {
            notebook.rememberStructure(sighting, world);
            if ("nether_fortress".equals(sighting.name()) || "stronghold".equals(sighting.name())) {
                HarnessMarks.milestone(helper, sighting.name());
            }
        }, worldName);
        foreman = new Foreman(body, mover, board, missions, inspector, new Planner(shared.cookbook()),
            shared.routePlans(), crew, steward, tutor, zones, results, db, notebook, log, settings.lab());
        gatherer.whenIdle(foreman::glance);
        questions = new Questions(new Choices(helper)::show);
        supervisor = new Supervisor(helper, notebook, board, fighter::engaged, fighter::running,
            System::currentTimeMillis);
        WorldTravel worldTravel = new WorldTravel(body, mover, pickup, vision, structures, helper, miner, tunneler);
        Builder structural = new Builder(body, mover, survivalPlace, miner);
        Interactor interactor = new Interactor(body, mover, miner);
        CropPlot cropPlot = new CropPlot(body, mover, miner, interactor);
        EntitySight entitySight = new EntitySight(main, helper);
        DoneWhen doneWhen = new DoneWhen(main, helper, inspector, structures, skillProgress, body::live);
        Playbook playbook = shared.playbook();
        MissionRunner runner = new MissionRunner(shared.router(), settings.agent(), missions,
            new MissionTools(foreman, shared.routePlans(), crew, missions, inspector, vision, senses, helper, questions,
                reactions, Names::biome, notebook, worldTravel, structural, interactor, entitySight, cropPlot,
                skillProgress).all(),
            senses::state, doneWhen::met, helper::say, System::currentTimeMillis,
            helper::name, fires, notebook, supervisor,
            () -> helper.online() ? Optional.of(helper.player().getLocation()) : Optional.empty(),
            () -> {
                mover.clearRouteMemory();
                skillProgress.clear();
            },
            playbook,
            (mission, tool) -> {
                if (!helper.online()) {
                    return Playbook.BodySnapshot.forTest(Playbook.BodySnapshot.Dimension.OVERWORLD, 64, 20, false,
                        false, false, true, false);
                }
                return main.call(() -> Playbook.snapshot(helper.player(), crew.sleeper().night(), mission.ownerName(),
                    16));
            });
        foreman.runMissionsWith(runner::run);
        helper.onDeath(spot -> {
            diedAt = Bukkit.getCurrentTick();
            org.bukkit.entity.Player dead = helper.player();
            String causeText = "unknown";
            if (dead != null) {
                var cause = dead.getLastDamageCause();
                causeText = cause == null ? "unknown" : cause.getCause().name().toLowerCase();
                log.info(helper.name() + " died at " + Pos.of(spot) + " from " + causeText + ", fighting "
                    + fighter.engaged() + ", around: " + Bestiary.nearby(dead, 16));
            }
            if (notebook != null) {
                notebook.rememberDeath(spot, causeText);
            }
            foreman.onDeath(spot);
        });

        watch = new Watch(plugin, helper);
        peek = new Peek(plugin, helper);
        Effects effects = new Effects(main, helper);
        commands = new Commands(main, helper, foreman, zones, watch, peek, effects);
        desk = new FrontDesk(shared.router(), settings.agent().deskModel(),
            new DeskTools(commands, foreman, missions, senses, effects)::all, missions, foreman::status, senses::state,
            questions, conversation, reactions, results, fires, helper::say, log, helper::names);
        listen(helper);
        listen(watch);
        listen(peek);
        listen(new BreakGuard(helper, policy, results::guardCaught, plugin.getLogger()));
        listen(new BaseWatch(plugin, policy, worldName));
        admin = new AdminCommand(this, helper, commands, desk, foreman, missions, peek, settings.lab());

        reflexes = new Reflexes(helper, fighter::engaged, fighter::running);
        if (Files.exists(folder.resolve(AWAY))) {
            plugin.getLogger().info(helper.name() + " stays out of " + worldName + " until /minegoon spawn.");
            return;
        }
        arrive();
    }

    private void arrive() {
        helper.spawn();
        foreman.resumeAfterRestart();
        plugin.getLogger().info(helper.name() + " is in " + worldName + ".");
    }

    private void stayAway(boolean away) {
        Path marker = folder.resolve(AWAY);
        try {
            if (away) {
                Files.writeString(marker, "");
            } else {
                Files.deleteIfExists(marker);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not " + (away ? "write " : "delete ") + marker + ": " + e.getMessage());
        }
    }

    /**
     * Whether a world folder exists, either where it was copied in or where
     * Paper moves it on first load: the main world's dimensions folder.
     */
    public static boolean saved(String name) {
        Path container = Bukkit.getWorldContainer().toPath();
        String main = Bukkit.getWorlds().getFirst().getName();
        return Files.isDirectory(container.resolve(name))
            || Files.isDirectory(container.resolve(main).resolve("dimensions").resolve("minecraft").resolve(name));
    }

    private void listen(Listener listener) {
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    private void closeDb() {
        if (db == null) {
            return;
        }
        try {
            db.close();
        } catch (SQLException e) {
            plugin.getLogger().warning("Could not close the database for " + worldName + ": " + e.getMessage());
        }
        db = null;
    }

    private void deleteState() {
        for (String name : List.of("minegoon.db", "minegoon.db-wal", "minegoon.db-shm", "results.jsonl", AWAY)) {
            try {
                Files.deleteIfExists(folder.resolve(name));
            } catch (IOException e) {
                plugin.getLogger().warning("Could not delete " + name + " for " + worldName + ": " + e.getMessage());
            }
        }
    }
}
