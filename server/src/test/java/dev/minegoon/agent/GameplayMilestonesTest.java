package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GameplayMilestonesTest {

    @Test
    void followNeedsProgressSamples() {
        SkillProgress progress = new SkillProgress();
        assertFalse(GameplayMilestones.followEvidence(progress));
        progress.recordFollowNearSample();
        progress.addFollowPathBlocks(20);
        assertFalse(GameplayMilestones.followEvidence(progress));
        progress.recordFollowNearSample();
        progress.recordFollowNearSample();
        assertTrue(GameplayMilestones.followEvidence(progress));
    }
}