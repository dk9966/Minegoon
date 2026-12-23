package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.Database;
import dev.minegoon.actions.Receipt;
import dev.minegoon.jobs.Gate.Choice;
import dev.minegoon.jobs.Gate.Option;
import dev.minegoon.jobs.Gate.Proposal;
import dev.minegoon.jobs.JobBoard;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Task;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import dev.minegoon.models.ModelFires;
import dev.minegoon.trips.Lender;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StewardTest {

    private static final UUID STEVE = UUID.randomUUID();
    private static final Task TASK = new Task(1, STEVE, "Steve", Material.IRON_INGOT.name(), 3, SearchOrders.NONE, null,
        Task.Status.ACTIVE, null, "world", 0, 64, 0, Set.of(), 0, 0, 0);
    private static final List<Option> NIGHT = List.of(
        new Option("dig_in", "dig in until morning", "I'll dig in."),
        new Option("keep", "keep working through the night", ""));

    @TempDir
    Path folder;

    private Database db;
    private final List<String> said = new ArrayList<>();
    private Inbox inbox;

    @BeforeEach
    void open() throws SQLException {
        db = new Database(folder.resolve("minegoon.db"));
        inbox = new Inbox(said::add);
    }

    @AfterEach
    void close() throws SQLException {
        db.close();
    }

    @Test
    void withNoModelTheRuleDoesWhatItWouldAlone() {
        ScriptedModel model = new ScriptedModel().off();
        assertEquals(new Choice("dig_in", null), steward(model).decide(night()));
        assertTrue(model.models.isEmpty());
    }

    @Test
    void theChosenOptionAndItsLineAreKept() {
        ScriptedModel model = new ScriptedModel()
            .then("choose", "{\"option\": \"keep\", \"say\": \"I have a sword, so I'll keep going.\"}");
        assertEquals(new Choice("keep", "I have a sword, so I'll keep going."), steward(model).decide(night()));
        assertEquals(List.of("desk"), model.models);
    }

    @Test
    void anOptionThatIsNotOfferedIsTurnedDownAndTheModelTriesAgain() {
        ScriptedModel model = new ScriptedModel()
            .then("choose", "{\"option\": \"fly\"}")
            .then("choose", "{\"option\": \"keep\"}");
        Choice choice = steward(model).decide(night());
        assertEquals("keep", choice.option());
        assertNull(choice.say());
        assertTrue(model.briefings.get(1).contains("refused: there is no option fly"), model.briefings.get(1));
    }

    @Test
    void noChoiceFallsBackToWhatTheRuleWouldDo() {
        ScriptedModel model = new ScriptedModel().then("inventory", "{}");
        assertEquals("dig_in", steward(model).decide(night()).option());
    }

    @Test
    void theModelStopsAfterItsTurnsWithoutChoosing() {
        ScriptedModel model = new ScriptedModel();
        for (int turn = 0; turn < Steward.MAX_TURNS + 2; turn++) {
            model.then("inventory", "{}");
        }
        assertEquals("dig_in", steward(model).decide(night()).option());
        assertEquals(Steward.MAX_TURNS, model.models.size());
    }

    @Test
    void askingThePlayerWaitsForTheirAnswer() {
        inbox = new Inbox(question -> {
            said.add(question);
            inbox.hear(STEVE, "sure, it's in the chest by the door");
        });
        ScriptedModel model = new ScriptedModel()
            .saying("Ooh, thanks!")
            .then("ask_player", "{\"text\": \"Can I borrow a sword?\"}")
            .then("choose", "{\"option\": \"keep\"}");
        steward(model).decide(night());
        assertEquals(List.of("Can I borrow a sword?", "Ooh, thanks!"), said);
        assertEquals("You: Can I borrow a sword?\nSteve: sure, it's in the chest by the door", model.heard.getFirst());
        assertTrue(model.briefings.get(1).contains("They said: sure, it's in the chest by the door\nYou said back: "
            + "Ooh, thanks!"), model.briefings.get(1));
    }

    @Test
    void gearToolsAreOfferedOnlyForGear() {
        ScriptedModel model = new ScriptedModel()
            .then("choose", "{\"option\": \"keep\"}")
            .then("choose", "{\"option\": \"keep\"}");
        Steward steward = steward(model);
        steward.decide(night());
        steward.decide(new Proposal(TASK, "I have no weapon.", NIGHT, Set.of(Lender.Kind.SWORD)));
        assertEquals(List.of("choose", "ask_player", "inventory"), names(model, 0));
        assertEquals(List.of("choose", "ask_player", "inventory", "player_gear"), names(model, 1));
        assertTrue(model.briefings.get(1).contains("Gear this is about: sword."), model.briefings.get(1));
    }

    @Test
    void takingFromAChestIsRefusedBeforeThePlayerAnswers() {
        ScriptedModel model = new ScriptedModel()
            .then("take_from_chest", "{\"x\": 1, \"y\": 64, \"z\": 2, \"item\": \"iron_sword\", \"count\": 1}")
            .then("choose", "{\"option\": \"keep\"}");
        steward(model, new GearTools(null, null, null, null, null).all())
            .decide(new Proposal(TASK, "I have no weapon.", NIGHT, Set.of(Lender.Kind.SWORD)));
        assertTrue(model.briefings.get(1).contains("refused: ask the player first"), model.briefings.get(1));
    }

    private static Proposal night() {
        return new Proposal(TASK, "It's night up here and I have no armor.", NIGHT);
    }

    private static List<String> names(ScriptedModel model, int turn) {
        List<String> names = new ArrayList<>();
        model.offered.get(turn).forEach(spec -> names.add(spec.getAsJsonObject().getAsJsonObject("function")
            .get("name").getAsString()));
        return names;
    }

    private Steward steward(ScriptedModel model) {
        return steward(model, List.of(
            Tool.of("player_gear", "says the player's gear", (args, decision) -> Receipt.confirmed("player_gear", "None."))));
    }

    private Steward steward(ScriptedModel model, List<Tool<Steward.Decision>> gear) {
        List<Tool<Steward.Decision>> looks = List.of(
            Tool.of("inventory", "says what is held", (args, decision) -> Receipt.confirmed("inventory", "Holding 3 bread.")));
        return new Steward(model, "desk", new MissionBoard(db, mission -> { }), new JobBoard(db), inbox,
            new Reactions(model, "quick", () -> List.of("Builder"), ModelFires.NONE, said::add,
                Logger.getAnonymousLogger()),
            name -> name.equals("Steve") ? Optional.of(STEVE) : Optional.empty(), looks, gear, () -> "at 0 64 0",
            ModelFires.NONE, Logger.getAnonymousLogger(), () -> "Builder");
    }
}
