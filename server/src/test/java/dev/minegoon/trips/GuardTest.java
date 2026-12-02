package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class GuardTest {

    @Test
    void theDiaryReadsOutWhatWasWrittenOnceAndSkipsRepeats() {
        Diary diary = new Diary();
        diary.write("ran from Zombie");
        diary.write("ran from Zombie");
        diary.write("stopped to heal");
        assertEquals("ran from Zombie; stopped to heal", diary.read());
        assertEquals("", diary.read());
    }

    @Test
    void theDiaryKeepsTheLatestEntriesAndCountsTheRest() {
        Diary diary = new Diary();
        for (int i = 1; i <= 10; i++) {
            diary.write("fought off Zombie " + i);
        }
        String read = diary.read();
        assertEquals("2 earlier things; fought off Zombie 3", read.substring(0, read.indexOf(';', 20)));
    }

    @Test
    void progressSaysWhatWasGainedAndUsed() {
        Map<Material, Integer> before = Map.of(Material.BREAD, 3, Material.COBBLESTONE, 4);
        Map<Material, Integer> after = Map.of(Material.BREAD, 2, Material.COBBLESTONE, 16, Material.COAL, 5);
        assertEquals("gained 12 cobblestone, 5 coal and used 1 bread", Retreat.progress(before, after));
        assertEquals("has the same things as before", Retreat.progress(before, before));
    }
}
