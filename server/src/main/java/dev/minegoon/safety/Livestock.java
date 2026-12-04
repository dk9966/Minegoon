package dev.minegoon.safety;

import dev.minegoon.world.BlockReader;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

/**
 * Animals someone keeps: named, on a lead, bred, hatched from an egg, or
 * standing by a build, such as a fenced pen or a glass chicken coop. Vanilla
 * does not record an owner, so a wild animal grazing beside a house counts
 * as kept too; leaving it alone is the safe side.
 */
final class Livestock {

    /**
     * Wild births. Paper still stamps animals made with a new chunk CHUNK_GEN, though it no longer fires the
     * event. DEFAULT is an animal from before Paper recorded why it spawned, so the pen check decides.
     */
    @SuppressWarnings("removal")
    private static final Set<SpawnReason> WILD = EnumSet.of(SpawnReason.NATURAL, SpawnReason.CHUNK_GEN,
        SpawnReason.DEFAULT);
    /** Half the width of a small pen, so an animal in the middle of one still sees its fence. */
    private static final int PEN = 6;

    private Livestock() {
    }

    /** Main thread. */
    static boolean kept(Entity entity) {
        if (!(entity instanceof Animals animal)) {
            return false;
        }
        return animal.customName() != null || animal.isLeashed() || !WILD.contains(animal.getEntitySpawnReason())
            || byBuild(BlockReader.live(animal.getWorld()), animal.getLocation());
    }

    private static boolean byBuild(BlockReader world, Location at) {
        int x = at.getBlockX();
        int y = at.getBlockY();
        int z = at.getBlockZ();
        for (int dy = -1; dy <= 2; dy++) {
            for (int dx = -PEN; dx <= PEN; dx++) {
                for (int dz = -PEN; dz <= PEN; dz++) {
                    if (PlayerMade.is(world.type(x + dx, y + dy, z + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
