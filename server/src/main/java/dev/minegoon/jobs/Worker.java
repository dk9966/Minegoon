package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Receipt;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.jobs.Mission.Status;
import dev.minegoon.trips.Bestiary;
import dev.minegoon.trips.Crew;
import dev.minegoon.trips.Fighter;
import dev.minegoon.trips.Retreat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Runs the helper's work on one worker thread, one thing at a time: a mission,
 * which the model works through tool by tool, or something a player asked for
 * directly, such as come or give. New work interrupts the old. A death
 * interrupts too, and the mission carries on once the helper stands again,
 * with a note saying where it died.
 */
public final class Worker {

    private static final int RESPAWN_WAIT_TICKS = 100;
    /** How long the game keeps a dead player's items on the ground. */
    private static final int DESPAWN_MINUTES = 5;

    private final Body body;
    private final MissionBoard missions;
    private final Crew crew;
    private final Logger log;
    private Thread worker;
    private LongConsumer missionRunner = id -> {
    };

    public Worker(Body body, MissionBoard missions, Crew crew, Logger log) {
        this.body = body;
        this.missions = missions;
        this.crew = crew;
        this.log = log;
    }

    /** How a mission runs on the worker thread, until it ends or the worker is interrupted. */
    public void runMissionsWith(LongConsumer runner) {
        missionRunner = runner;
    }

    /** Starts a mission for a request in place of whatever was running. Returns its id. */
    public synchronized long undertake(UUID owner, String ownerName, Location home, String request) {
        endMission(Status.CANCELLED, "replaced by a new request");
        long id = missions.create(owner, ownerName, home, request);
        launch("mission-" + id, () -> missionRunner.accept(id));
        return id;
    }

    /** The mission being worked on or paused, if any. */
    public Optional<Mission> current() {
        return missions.current();
    }

    public synchronized void stop() {
        halt();
        endMission(Status.CANCELLED, "stopped by a player").ifPresentOrElse(
            what -> say("Stopped working on " + what + "."),
            () -> say("I'm not working on anything."));
    }

    public synchronized void pause() {
        if (pauseActive("paused by a player")) {
            say("Paused. Say resume when you want me to carry on.");
        } else {
            say("I'm not working on anything.");
        }
    }

    public synchronized void resume() {
        missions.current().filter(paused -> paused.status() == Status.PAUSED).ifPresentOrElse(mission -> {
            missions.setStatus(mission.id(), Status.ACTIVE, null);
            say("Carrying on with " + mission.describe() + ".");
            launch("mission-" + mission.id(), () -> missionRunner.accept(mission.id()));
        }, () -> say("Nothing is paused."));
    }

    /** Picks up an active mission after a server restart. */
    public synchronized void resumeAfterRestart() {
        missions.current().filter(active -> active.status() == Status.ACTIVE).ifPresent(mission ->
            launch("mission-" + mission.id(), () -> {
                awaitStanding();
                say("Picking up where I left off: " + mission.describe() + ".");
                missionRunner.accept(mission.id());
            }));
    }

    public synchronized void come(UUID player) {
        pauseActive("called over by a player");
        launch("come", () -> {
            crew.homecoming().comeTo(player);
            say("Here.");
        });
    }

    /** Hands over what the latest mission had to get: the items its plan checks for. */
    public synchronized void give(UUID player) {
        pauseActive("handing items over");
        List<ItemSet> wanted = missions.current().or(() -> missions.recent(1).stream().findFirst())
            .map(Mission::plan).map(Mission.Plan::doneWhen).orElse(List.of()).stream()
            .filter(check -> check.kind() == Check.Kind.HAVE)
            .map(check -> ItemSet.parse(check.item()))
            .filter(Objects::nonNull)
            .map(ItemSet::of)
            .toList();
        launch("give", () -> {
            List<String> handed = new ArrayList<>();
            for (ItemSet items : wanted) {
                int count = crew.homecoming().deliver(player, null, items, Integer.MAX_VALUE);
                if (count > 0) {
                    handed.add(count + " " + items.name());
                }
            }
            say(handed.isEmpty() ? "I have nothing to hand over." : "Here you go: " + String.join(", ", handed) + ".");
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

    /** Runs one piece of work by hand, such as a practice walk or a single tool, pausing the mission. */
    public synchronized void drill(String name, Runnable drill) {
        pauseActive(name);
        launch(name, drill);
    }

    /**
     * Called the moment the helper dies, before it respawns. The call that was
     * running ends there, and the mission reads where it died and carries on
     * once the helper stands again.
     */
    public synchronized void onDeath(Location spot) {
        halt();
        missions.current().filter(active -> active.status() == Status.ACTIVE).ifPresent(mission -> {
            long id = mission.id();
            mission.pending().ifPresent(line -> missions.close(id, Receipt.refused(line.tool(),
                "I died before it finished.")));
            missions.died(id);
            missions.append(id, Mission.Line.note("I died at " + spot.getBlockX() + " " + spot.getBlockY() + " "
                + spot.getBlockZ() + ". What I held lies there for " + DESPAWN_MINUTES
                + " minutes; recover_items goes back for it."));
            launch("mission-" + id, () -> {
                awaitStanding();
                missionRunner.accept(id);
            });
        });
    }

    /** Stops the worker without changing the mission, so an active one resumes after a restart. */
    public synchronized void shutdown() {
        halt();
    }

    public List<String> status() {
        List<String> lines = new ArrayList<>();
        missions.current().ifPresent(mission -> lines.add((mission.status() == Status.PAUSED
                ? "Paused (" + mission.reason() + ")" : "Working") + " on " + mission.describe() + ", turn "
            + mission.turns() + mission.pending().map(call -> ", now " + call.tool() + " " + call.args()).orElse("")
            + "."));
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

    private boolean pauseActive(String reason) {
        Optional<Mission> mission = missions.current().filter(running -> running.status() == Status.ACTIVE);
        mission.ifPresent(running -> missions.setStatus(running.id(), Status.PAUSED, reason));
        halt();
        return mission.isPresent();
    }

    /** Ends the current mission, if there is one, and says which it was. */
    private Optional<String> endMission(Status status, String reason) {
        Optional<Mission> mission = missions.current();
        mission.ifPresent(ended -> missions.setStatus(ended.id(), status, reason));
        return mission.map(Mission::describe);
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
            } catch (ActionFailed | Retreat.Stopped failure) {
                say("I couldn't do that: " + failure.getMessage() + ".");
            } catch (RuntimeException e) {
                log.log(Level.SEVERE, "Helper work failed", e);
                say("Something went wrong on my side: " + e.getMessage());
            }
        });
    }

    /** Ends the mission's running tool call at its next check, so the model hears why first. */
    public void recall(String reason) {
        crew.retreat().recall(reason);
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
}
