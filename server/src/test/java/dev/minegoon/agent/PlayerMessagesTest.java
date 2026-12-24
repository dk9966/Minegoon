package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Task;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlayerMessagesTest {

    @Test
    void explainsInternalLimitsInPlainEnglish() {
        assertTrue(PlayerMessages.explainLimit("I needed to rethink more than 12 times").contains("fresh approach"));
        assertTrue(PlayerMessages.explainLimit("I used all 40 turns").contains("more steps"));
    }

    @Test
    void skipsReactionForMissionRequests() {
        assertTrue(PlayerMessages.skipInstantReaction("build a starter shelter here"));
        assertFalse(PlayerMessages.skipInstantReaction("get 5 oak logs"));
        assertFalse(PlayerMessages.skipInstantReaction("what are you holding?"));
        assertFalse(PlayerMessages.skipInstantReaction("hey builder, what's up"));
    }

    @Test
    void hidesHarnessTimeoutsAndJavaErrors() {
        assertEquals("this took too long", PlayerMessages.explainLimit("harness trip timeout"));
        assertTrue(PlayerMessages.workStopped("the job", "harness trip timeout").contains("try again"));
        assertTrue(PlayerMessages.workStopped("\"Bridge across the gap ahead\"", "harness trip timeout")
            .contains("bridge"));
        assertFalse(PlayerMessages.workStopped("the job", "STONE_SWORD isn't a block type").contains("STONE_SWORD"));
    }

    @Test
    void polishFinishStripsHarnessLeakStrings() {
        assertEquals(
            "Killed the zombies near the start point and stayed within 16 blocks.",
            PlayerMessages.polishFinish(
                "Killed the zombies near the start point and stayed within 16 blocks of -32 70 -48."));
        assertEquals(
            "Got across to the far terrain without jumping off the side.",
            PlayerMessages.polishFinish("Got across to the far terrain ) without jumping off the side."));
        assertEquals(
            "Bridged to the far terrain without jumping off the side.",
            PlayerMessages.polishFinish(
                "Bridged to the far terrain (at -29 68 -38) without jumping off the side."));
    }

    @Test
    void polishFinishStripsCoordinatesWithoutChangingMeaning() {
        assertEquals("Handled the zombies near.",
            PlayerMessages.polishFinish("Handled the zombies near (-32, 70, -48)."));
        assertEquals("Marker was at.",
            PlayerMessages.polishFinish("Marker was at (-32 70 -48)."));
        assertEquals("Back within 16 blocks of the start.",
            PlayerMessages.polishFinish("Back within 16 blocks of the start , (0, 0, 0)."));
        assertEquals("Still one hostile left at the edge.",
            PlayerMessages.polishFinish("Still one hostile left at the edge at -32 70 -48."));
    }

    @Test
    void polishFinishHumanizesToolNames() {
        assertFalse(PlayerMessages.polishFinish("handed them over with bring_back").contains("bring_back"));
        assertFalse(PlayerMessages.polishFinish("handed them over with bring_back").contains("bring_back"));
        assertTrue(PlayerMessages.polishFinish("handed them over with bring_back").toLowerCase().contains("handed"));
    }

    @Test
    void explainLimitStripsCoordinates() {
        assertFalse(PlayerMessages.explainLimit("failed at -32 67 -48").contains("-32"));
        assertFalse(PlayerMessages.workStopped("job", "blocked at (-32, 70, -48)").contains("70"));
    }

    @Test
    void missionStoppedDoesNotQuoteFullPrompt() {
        String longPrompt = "Build a small enclosed shelter with walls and roof around you, leaving a one-block door gap, using survival blocks only.";
        Mission mission = new Mission(1, UUID.randomUUID(), "Steve", longPrompt, Task.Status.BLOCKED,
            "timeout", "world", 0, 64, 0, null, List.of(), 0, 0, 0.0, 0, System.currentTimeMillis());
        String msg = PlayerMessages.missionStopped(mission, "harness trip timeout");
        assertFalse(msg.contains("\"Build"));
        assertTrue(msg.contains("shelter") || msg.contains("building"));
    }

    @Test
    void openingIsOneLine() {
        Mission mission = new Mission(1, UUID.randomUUID(), "Steve", "build shelter", Task.Status.ACTIVE, null,
            "world", 0, 64, 0, null, List.of(), 0, 0, 0.0, 0, System.currentTimeMillis());
        assertEquals("On it — building your starter shelter.",
            PlayerMessages.missionOpening(mission, "hollow starter shelter."));
        Mission logs = new Mission(2, UUID.randomUUID(), "Steve", "chop 4 oak logs from nearby trees",
            Task.Status.ACTIVE, null, "world", 0, 64, 0, null, List.of(), 0, 0, 0.0, 0, System.currentTimeMillis());
        assertEquals("On it — grabbing 4 oak logs for you.", PlayerMessages.missionOpening(logs, "get logs"));
    }
}