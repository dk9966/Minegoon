package dev.minegoon.trips;

import java.util.List;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;

/** Forces melee or shield engagement instead of idle getaway when already under attack. */
public final class DefendUnderFirePolicy {

    public static final double CLOSE_THREAT = 6;
    public static final double LOW_HEALTH = 12;

    private DefendUnderFirePolicy() {
    }

    public static boolean mustEngageNotFlee(Player self, List<LivingEntity> hostiles) {
        if (hostiles.isEmpty()) {
            return false;
        }
        if (self.getHealth() <= LOW_HEALTH) {
            return true;
        }
        if (recentHostileProjectileHit(self)) {
            return true;
        }
        boolean shield = hasShield(self);
        for (LivingEntity foe : hostiles) {
            if (!(foe instanceof Monster)) {
                continue;
            }
            double dist = reach(self, foe);
            if (dist > CLOSE_THREAT) {
                continue;
            }
            if (hunting(self, foe)) {
                return true;
            }
            if (shield && foe instanceof AbstractSkeleton) {
                return true;
            }
        }
        return false;
    }

    public static boolean recentHostileProjectileHit(Player self) {
        if (self.getNoDamageTicks() <= 0) {
            return false;
        }
        var cause = self.getLastDamageCause();
        if (!(cause instanceof org.bukkit.event.entity.EntityDamageByEntityEvent by)) {
            return false;
        }
        if (by.getDamager() instanceof Projectile projectile
            && projectile.getShooter() instanceof Monster) {
            return true;
        }
        return by.getDamager() instanceof Monster;
    }

    public static boolean safeToCraftReplacement(Player self) {
        return self.getHealth() > LOW_HEALTH && !mustEngageNotFlee(self, nearbyHostiles(self));
    }

    private static List<LivingEntity> nearbyHostiles(Player self) {
        return self.getNearbyEntities(CLOSE_THREAT, CLOSE_THREAT, CLOSE_THREAT).stream()
            .filter(entity -> entity instanceof LivingEntity living && !living.isDead())
            .map(LivingEntity.class::cast)
            .filter(foe -> Bestiary.hostileTo(self, foe))
            .toList();
    }

    private static boolean hasShield(Player self) {
        if (self.getInventory().getItemInOffHand().getType() == org.bukkit.Material.SHIELD) {
            return true;
        }
        for (ItemStack stack : self.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == org.bukkit.Material.SHIELD) {
                return true;
            }
        }
        return false;
    }

    private static boolean hunting(Player self, LivingEntity entity) {
        return entity instanceof Mob mob && mob.getTarget() != null
            && mob.getTarget().getUniqueId().equals(self.getUniqueId());
    }

    private static double reach(Player self, LivingEntity foe) {
        return dev.minegoon.world.WorldLocations.distanceOrInfinite(foe.getLocation(), self.getLocation());
    }
}