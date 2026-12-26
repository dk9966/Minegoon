package dev.minegoon.trips;

import java.util.List;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

/** When armed and hostiles are already on the helper, stand and fight instead of fleeing into a corner. */
public final class DefendCloseQuartersPolicy {

    public static final double CLOSE_FIGHT = 5;

    private DefendCloseQuartersPolicy() {
    }

    public static boolean standAndFight(Player self, List<LivingEntity> hostiles, boolean armed) {
        if (!armed || hostiles.isEmpty()) {
            return false;
        }
        return hostiles.stream().allMatch(foe -> hunting(self, foe) && reach(self, foe) <= CLOSE_FIGHT);
    }

    /** Package-visible decomposition for unit tests. */
    static boolean standAndFightWhen(boolean armed, boolean allHunting, boolean allClose) {
        return armed && allHunting && allClose;
    }

    private static boolean hunting(Player self, LivingEntity entity) {
        return entity instanceof Mob mob && mob.getTarget() != null
            && mob.getTarget().getUniqueId().equals(self.getUniqueId());
    }

    private static double reach(Player self, LivingEntity foe) {
        return dev.minegoon.world.WorldLocations.distanceOrInfinite(foe.getLocation(), self.getLocation());
    }
}