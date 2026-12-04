package dev.minegoon.safety;

import java.util.EnumSet;
import java.util.Set;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

/**
 * Animals someone keeps, wherever they wander: named, on a lead, bred, or
 * hatched from an egg. Animals in someone's base are theirs too; {@link Bases}
 * covers those.
 */
final class Livestock {

    /**
     * Wild births. Paper still stamps animals made with a new chunk CHUNK_GEN, though it no longer fires the
     * event. DEFAULT is an animal from before Paper recorded why it spawned.
     */
    @SuppressWarnings("removal")
    private static final Set<SpawnReason> WILD = EnumSet.of(SpawnReason.NATURAL, SpawnReason.CHUNK_GEN,
        SpawnReason.DEFAULT);

    private Livestock() {
    }

    static boolean kept(Entity entity) {
        return entity instanceof Animals animal && (animal.customName() != null || animal.isLeashed()
            || !WILD.contains(animal.getEntitySpawnReason()));
    }
}
