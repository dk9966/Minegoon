package dev.minegoon.trips;

import org.bukkit.block.Block;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/** When the survival reflex should mine at vanilla speed to stop suffocation. */
public final class SuffocationReflexPolicy {

    private SuffocationReflexPolicy() {
    }

    public static boolean shouldRelieve(EntityDamageEvent cause, int noDamageTicks, Block eyeBlock) {
        if (eyeBlock.getType().isOccluding()) {
            return true;
        }
        return activelySuffocating(cause, noDamageTicks);
    }

    public static boolean activelySuffocating(EntityDamageEvent cause, int noDamageTicks) {
        return cause != null && cause.getCause() == DamageCause.SUFFOCATION && noDamageTicks > 0;
    }

    /** Block to mine at vanilla speed; null when the head is not inside an occluding block. */
    public static Block blockToMine(Block eyeBlock) {
        return eyeBlock.getType().isOccluding() ? eyeBlock : null;
    }
}