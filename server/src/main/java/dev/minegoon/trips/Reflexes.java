package dev.minegoon.trips;

import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Placer;
import dev.minegoon.actions.Surfacing;
import org.bukkit.event.entity.EntityDamageEvent;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import dev.minegoon.world.path.Air;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * What the helper does on its own every tick, whatever job it is on: empty a
 * water bucket under itself before a fall lands, get out of lava or off a
 * magma block, come up for air before it runs out, get clear of a hissing
 * creeper, eat when hurt or hungry, and hit monsters that come close with the
 * best weapon carried, shield in the off hand. Eating uses the off hand so the
 * tool in the main hand stays put. Eating and hitting wait while a real fight or a getaway has
 * the body, and the creeper dodge waits for a fight; falls, burns and breathing
 * do not. Main thread only.
 */
public final class Reflexes {

    private static final Controls TREAD = new Controls(0, 0, true, false);
    private static final double FIGHT_RANGE = 3;
    private static final double THREAT_RANGE = 5;
    private static final double CAVE_THREAT_RANGE = 4;
    private static final double RANGED_FIGHT_RANGE = 5.5;
    private static final float READY = 0.9f;
    /** Falls shorter than this far (with no steep drop ahead) skip a water clutch. */
    private static final double SAFE_FALL = 3;
    /** Minimum fall distance before clutching is considered. */
    private static final double CLUTCH_FALL = 4;
    /** Feet this close above the ground at most: the eyes can still reach the block to pour on. */
    private static final double POUR_HEIGHT = 2.8;
    private static final int DRESS_EVERY = 20;
    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** How far a hissing creeper is noticed, and how close is too close to outrun its blast. */
    private static final double BLAST_RANGE = 7;
    private static final double BLAST_CLOSE = 3.5;
    /**
     * A creeper after the helper starts its fuse within three blocks, and a
     * player with no shield cannot outrun one lit that close. It is backed away
     * from a little before that.
     */
    private static final double SWELLS_AT = 4.5;
    /** Back away from any creeper this close while mining or walking (not only when hissing). */
    private static final double CREEPER_BACK_AWAY = 5.0;

    private final Helper helper;
    private final BooleanSupplier fighting;
    private final BooleanSupplier running;
    private boolean dodging;
    private Pos poured;
    private int retaliateTicks;
    private int lastNoDamageTicks;
    private int lastHostileHitTick = -1_000_000;
    private static final int HOSTILE_HIT_WINDOW = 140;
    /** Came up short of air, and stays up until it has its breath back. */
    private boolean winded;
    private final SuffocationMiningProgress suffocationDig = new SuffocationMiningProgress();

    public Reflexes(Helper helper, BooleanSupplier fighting, BooleanSupplier running) {
        this.helper = helper;
        this.fighting = fighting;
        this.running = running;
    }

    public void tick() {
        Player player = helper.player();
        if (player == null || player.isDead()) {
            poured = null;
            winded = false;
            suffocationDig.reset();
            return;
        }
        if (player.getFireTicks() > 0 && !player.isInWater()) {
            if (extinguishSelf(player)) {
                return;
            }
            escape(player);
            return;
        }
        if (player.isInLava() || FakePlayer.grounded(player) && Blocks.harmful(FakePlayer.under(player).getType())) {
            escape(player);
            return;
        }
        if (breathe(player)) {
            return;
        }
        if (relieveSuffocation(player)) {
            return;
        }
        noteHostileHit(player);
        if (player.getTicksLived() % DRESS_EVERY == 0 || recentlyHurt(player)) {
            Wardrobe.dress(player);
        }
        retaliateTicks = Math.max(0, retaliateTicks - 1);
        if (recentlyHurt(player)) {
            retaliateTicks = Math.min(HOSTILE_HIT_WINDOW, retaliateTicks + 20);
        }
        if (clutch(player)) {
            return;
        }
        if (fighting.getAsBoolean() || retaliateTicks > 0) {
            eat(player, eatWhileThreatened(player));
            fight(player);
            if (fighting.getAsBoolean()) {
                return;
            }
        }
        if (blast(player) || running.getAsBoolean()) {
            return;
        }
        eat(player, eatBelow(player));
        fight(player);
    }

    /**
     * Hurt, it eats whenever there is room, since health comes back fastest on
     * a full bar. Otherwise it waits until the next bite fits whole.
     */
    static int eatWhileThreatened(Player player) {
        return eatThresholdFor(Vitals.of(player), caveMeleeThreat(player, CAVE_THREAT_RANGE), Food.bite(player));
    }

    static int eatThresholdFor(Vitals vitals, boolean caveThreat, int biteRoom) {
        if (vitals.lowHealth() || caveThreat) {
            return Vitals.FULL;
        }
        if (vitals.food() < Vitals.REGENERATES_AT && vitals.carried() > 0) {
            return Vitals.REGENERATES_AT;
        }
        return Vitals.FULL + 1 - biteRoom;
    }

  /** Skeleton or enderman close enough to trade hits during a cave trip. */
    static boolean caveMeleeThreat(Player player, double range) {
        org.bukkit.World world = player.getWorld();
        return player.getNearbyEntities(range, range, range).stream()
            .filter(entity -> entity.getWorld().equals(world))
            .filter(entity -> entity instanceof Enderman || entity instanceof AbstractSkeleton)
            .filter(entity -> Bestiary.hostileTo(player, entity))
            .anyMatch(entity -> reach((LivingEntity) entity, player) <= range);
    }

    private static int eatBelow(Player player) {
        Vitals vitals = Vitals.of(player);
        if (vitals.hurt()) {
            return Vitals.FULL;
        }
        if (vitals.food() < Vitals.REGENERATES_AT && vitals.carried() > 0) {
            return Vitals.REGENERATES_AT;
        }
        return Vitals.FULL + 1 - Food.bite(player);
    }

    private static boolean stalking(Player player, Creeper creeper) {
        return creeper.getTarget() != null && creeper.getTarget().getUniqueId().equals(player.getUniqueId());
    }

    /**
     * A hissing creeper close by while no fight has the body, as while mining,
     * or one after the helper about to come into fuse range: shield up facing
     * it when it is too close to outrun, otherwise turn and sprint until it
     * gives up. True while it has the body.
     */
    private boolean blast(Player player) {
        Location feet = player.getLocation();
        org.bukkit.World world = feet.getWorld();
        Creeper creeper = player.getNearbyEntities(BLAST_RANGE, BLAST_RANGE, BLAST_RANGE).stream()
            .filter(entity -> entity.getWorld().equals(world))
            .filter(entity -> entity instanceof Creeper lit && !lit.isDead())
            .map(Creeper.class::cast)
            .filter(lit -> {
                double dist = dev.minegoon.world.WorldLocations.distanceOrInfinite(lit.getLocation(), feet);
                return dist <= CREEPER_BACK_AWAY || lit.getFuseTicks() > 0
                    || stalking(player, lit) && dist < SWELLS_AT;
            })
            .filter(player::hasLineOfSight)
            .min(Comparator.comparingDouble(lit -> dev.minegoon.world.WorldLocations
                .distanceOrInfinite(lit.getLocation(), player.getLocation())))
            .orElse(null);
        if (creeper == null) {
            if (dodging) {
                dodging = false;
                Fighter.lowerShield(player);
            }
            return false;
        }
        dodging = true;
        Double distance = dev.minegoon.world.WorldLocations.distanceOrNull(creeper.getLocation(),
            player.getLocation());
        if (distance == null) {
            return false;
        }
        Look.at(player, creeper.getLocation().add(0, 0.9, 0));
        if (distance <= CREEPER_BACK_AWAY && Fighter.raiseShield(player)) {
            helper.override(CombatMoves.guard(player, new Controls(-1, 0, false, false)));
            return true;
        }
        if (distance < BLAST_CLOSE && Fighter.raiseShield(player)) {
            helper.override(CombatMoves.guard(player, new Controls(-1, 0, false, false)));
            return true;
        }
        Fighter.lowerShield(player);
        Location at = player.getLocation();
        Look.toward(player, 2 * at.getX() - creeper.getLocation().getX(), 2 * at.getZ() - creeper.getLocation().getZ());
        boolean room = player.getWorld().getBlockAt(player.getLocation().getBlockX(),
            player.getLocation().getBlockY() + 2, player.getLocation().getBlockZ()).isPassable();
        boolean jump = FakePlayer.grounded(player) && (room || player.getTicksLived() % 3 == 0);
        helper.override(CombatMoves.guard(player, new Controls(1, 0, jump, true)));
        return true;
    }

    /** Starts a bite when the food bar is under {@code below}. False when there is nothing to eat. */
    public static boolean eat(Player player, int below) {
        if (player.hasActiveItem() || player.getFoodLevel() >= below) {
            return true;
        }
        PlayerInventory inventory = player.getInventory();
        if (!Food.edible(inventory.getItemInOffHand().getType())) {
            int slot = Food.bestSlot(player);
            if (slot < 0) {
                return false;
            }
            ItemStack food = inventory.getItem(slot);
            inventory.setItem(slot, inventory.getItemInOffHand());
            inventory.setItemInOffHand(food);
        }
        player.startUsingItem(EquipmentSlot.OFF_HAND);
        return true;
    }

    /**
     * Pours water where a hurtful fall is about to land, looking straight down,
     * and once landed scoops it back up. True while it has the hands.
     */
    private boolean clutch(Player player) {
        boolean landed = FakePlayer.grounded(player) || player.isInWater();
        if (poured != null) {
            if (!landed) {
                return true;
            }
            if (Hands.hold(player, Material.BUCKET)) {
                FakePlayer.face(player, player.getLocation().getYaw(), 90);
                FakePlayer.use(player);
            }
            poured = null;
            return true;
        }
        if (landed || player.getFallDistance() < CLUTCH_FALL || player.getVelocity().getY() >= 0
            || !player.getInventory().contains(Material.WATER_BUCKET)) {
            return false;
        }
        Location at = player.getLocation();
        World world = player.getWorld();
        int floor = at.getBlockY() - 1;
        while (floor > at.getBlockY() - 4 && Blocks.passable(world.getType(at.getBlockX(), floor, at.getBlockZ()))) {
            floor--;
        }
        Material ground = world.getType(at.getBlockX(), floor, at.getBlockZ());
        double height = at.getY() - (floor + 1);
        if (Blocks.passable(ground) || Blocks.water(ground) || height > POUR_HEIGHT
            || player.getFallDistance() + height < CLUTCH_FALL) {
            return false;
        }
        Hands.hold(player, Material.WATER_BUCKET);
        FakePlayer.face(player, at.getYaw(), 90);
        if (FakePlayer.use(player)) {
            poured = new Pos(at.getBlockX(), floor + 1, at.getBlockZ());
        }
        return true;
    }

    /**
     * Under water, works out the swim to the nearest place the head is out, and
     * sets off once the air left would cover it with only {@link Air#SPARE} to
     * spare, or at once when no air is in reach. A route only dives as far as
     * that leaves it, so this is for when the swim goes wrong. Back up, it treads water until
     * its air is full again. True while it has the body.
     */
    private boolean relieveSuffocation(Player player) {
        if (fighting.getAsBoolean() || running.getAsBoolean()) {
            return false;
        }
        Block eye = player.getEyeLocation().getBlock();
        EntityDamageEvent cause = player.getLastDamageCause();
        if (!SuffocationReflexPolicy.shouldRelieve(cause, player.getNoDamageTicks(), eye)) {
            suffocationDig.reset();
            return false;
        }
        Block target = SuffocationReflexPolicy.blockToMine(eye);
        if (target == null) {
            suffocationDig.reset();
            return false;
        }
        Look.at(player, target.getLocation().add(0.5, 0.5, 0.5));
        player.swingMainHand();
        if (!suffocationDig.readyToBreak(player, target)) {
            helper.override(new Controls(0, 0, false, false));
            return true;
        }
        suffocationDig.reset();
        if (player.breakBlock(target)) {
            helper.override(new Controls(0, 0, false, false));
            return true;
        }
        return false;
    }

    private boolean breathe(Player player) {
        if (!player.isUnderWater()) {
            winded &= player.isInWater() && !FakePlayer.grounded(player)
                && player.getRemainingAir() < player.getMaximumAir();
            if (winded) {
                helper.override(TREAD);
            }
            return winded;
        }
        List<Pos> way = Surfacing.way(player);
        winded |= way == null || !Air.lasts(player.getRemainingAir(), Air.ticks(way));
        if (winded) {
            helper.override(Surfacing.along(player, way));
        }
        return winded;
    }

    /** Swims or jumps toward the nearest column with solid footing that does not burn. */
    private void escape(Player player) {
        Location at = player.getLocation();
        World world = player.getWorld();
        int y = at.getBlockY();
        if (player.isInLava() && tryLavaStep(player)) {
            return;
        }
        for (int[] d : AROUND) {
            int x = at.getBlockX() + d[0];
            int z = at.getBlockZ() + d[1];
            for (int up = 0; up <= 2; up++) {
                if (Blocks.ground(world.getType(x, y + up - 1, z)) && Blocks.passable(world.getType(x, y + up, z))
                    && Blocks.passable(world.getType(x, y + up + 1, z))) {
                    Look.toward(player, x + 0.5, z + 0.5);
                    helper.override(CombatMoves.guard(player, new Controls(1, 0, up > 0, false)));
                    return;
                }
            }
        }
        helper.override(new Controls(0, 0, true, false));
    }

    private boolean tryLavaStep(Player player) {
        Location at = player.getLocation();
        World world = player.getWorld();
        for (Material material : Placer.THROWAWAY) {
            if (!Hands.hold(player, material)) {
                continue;
            }
            for (int[] d : AROUND) {
                int x = at.getBlockX() + d[0];
                int z = at.getBlockZ() + d[1];
                int y = at.getBlockY();
                if (!Blocks.passable(world.getBlockAt(x, y, z).getType())) {
                    continue;
                }
                Block support = world.getBlockAt(x, y - 1, z);
                if (support.getType().isSolid() && FakePlayer.useOn(player, support, BlockFace.UP)) {
                    Look.toward(player, x + 0.5, z + 0.5);
                    helper.override(CombatMoves.guard(player, new Controls(1, 0, false, false)));
                    return true;
                }
            }
        }
        return false;
    }

    private void noteHostileHit(Player player) {
        int ndt = player.getNoDamageTicks();
        if (ndt > 0 && lastNoDamageTicks == 0) {
            var cause = player.getLastDamageCause();
            if (cause instanceof org.bukkit.event.entity.EntityDamageByEntityEvent by) {
                boolean hostile = by.getDamager() instanceof Monster
                    || by.getDamager() instanceof Projectile projectile
                    && projectile.getShooter() instanceof Monster;
                if (hostile) {
                    lastHostileHitTick = player.getTicksLived();
                    retaliateTicks = Math.min(HOSTILE_HIT_WINDOW, retaliateTicks + 24);
                }
            }
        }
        lastNoDamageTicks = ndt;
    }

    private boolean recentlyHurt(Player player) {
        return player.getTicksLived() - lastHostileHitTick <= HOSTILE_HIT_WINDOW;
    }

    private boolean extinguishSelf(Player player) {
        if (!player.getInventory().contains(Material.WATER_BUCKET)) {
            return false;
        }
        Location at = player.getLocation();
        if (!Hands.hold(player, Material.WATER_BUCKET)) {
            return false;
        }
        FakePlayer.face(player, at.getYaw(), 90);
        return FakePlayer.use(player);
    }

    private void fight(Player player) {
        double reach = recentlyHurt(player) || nearbyThreat(player) || caveMeleeThreat(player, CAVE_THREAT_RANGE)
            ? RANGED_FIGHT_RANGE : THREAT_RANGE;
        Enderman enderman = nearestEnderman(player, CAVE_THREAT_RANGE);
        if (enderman != null && player.getInventory().getItemInOffHand().getType() == Material.SHIELD) {
            Look.at(player, enderman.getBoundingBox().getCenter().toLocation(player.getWorld()));
            if (Fighter.raiseShield(player)) {
                helper.override(CombatMoves.guard(player, new Controls(0.35f, 0, false, false)));
                return;
            }
        }
        AbstractSkeleton archer = nearestArcher(player, reach + 2);
        if (archer != null && reach(archer, player) > FIGHT_RANGE
            && player.getInventory().getItemInOffHand().getType() == Material.SHIELD) {
            Look.at(player, archer.getBoundingBox().getCenter().toLocation(player.getWorld()));
            if (Fighter.raiseShield(player)) {
                helper.override(CombatMoves.guard(player, new Controls(0.35f, 0, false, false)));
                return;
            }
        }
        Optional<LivingEntity> enemy = nearestMeleeFoe(player, reach);
        if (enemy.isEmpty()) {
            return;
        }
        if (player.getAttackCooldown() < READY) {
            return;
        }
        LivingEntity foe = enemy.get();
        Look.at(player, foe.getBoundingBox().getCenter().toLocation(player.getWorld()));
        // Mid-bite the off hand holds the food, so arming waits for the bite to end.
        if (!player.hasActiveItem()) {
            Material held = player.getInventory().getItemInMainHand().getType();
            Fighter.arm(player);
            // A swap restarts the attack charge, so the weapon swings on a later tick.
            if (player.getInventory().getItemInMainHand().getType() != held) {
                return;
            }
        }
        player.attack(foe);
        player.swingMainHand();
    }

    /**
     * Hostile in melee range worth reflex swings. Package-visible for unit tests — when
     * empty, {@link #fight(Player)} must not call {@link Fighter#wield} or swap tools.
     */
    static Optional<LivingEntity> nearestMeleeFoe(Player player, double reach) {
        org.bukkit.World fightWorld = player.getWorld();
        return player.getNearbyEntities(reach, reach, reach).stream()
            .filter(entity -> entity.getWorld().equals(fightWorld))
            .filter(entity -> entity instanceof LivingEntity && Bestiary.hostileTo(player, entity))
            .map(LivingEntity.class::cast)
            .filter(foe -> huntingMe(player, foe) && reach(foe, player) <= THREAT_RANGE
                || reach(foe, player) <= FIGHT_RANGE)
            .filter(player::hasLineOfSight)
            .min(Comparator.comparingDouble(foe -> dev.minegoon.world.WorldLocations
                .distanceOrInfinite(foe.getLocation(), player.getLocation())));
    }

    /** True when reflex fight logic may equip a melee weapon this tick. */
    static boolean shouldEquipMeleeForFight(Optional<LivingEntity> meleeFoe, boolean shieldingArcher) {
        return shieldingArcher || meleeFoe.isPresent();
    }

    private static boolean huntingMe(Player self, LivingEntity entity) {
        return entity instanceof org.bukkit.entity.Mob mob && mob.getTarget() != null
            && mob.getTarget().getUniqueId().equals(self.getUniqueId());
    }

    private static Enderman nearestEnderman(Player player, double radius) {
        return player.getNearbyEntities(radius, radius, radius).stream()
            .filter(entity -> entity instanceof Enderman em && !em.isDead())
            .map(Enderman.class::cast)
            .filter(em -> Bestiary.hostileTo(player, em))
            .filter(em -> huntingMe(player, em) || reach(em, player) <= CAVE_THREAT_RANGE)
            .min(Comparator.comparingDouble(em -> reach(em, player)))
            .orElse(null);
    }

    private static AbstractSkeleton nearestArcher(Player player, double radius) {
        return player.getNearbyEntities(radius, radius, radius).stream()
            .filter(entity -> entity instanceof AbstractSkeleton sk && !sk.isDead())
            .map(AbstractSkeleton.class::cast)
            .filter(sk -> huntingMe(player, sk))
            .min(Comparator.comparingDouble(sk -> reach(sk, player)))
            .orElse(null);
    }

    private static double reach(LivingEntity foe, Player self) {
        return dev.minegoon.world.WorldLocations.distanceOrInfinite(foe.getLocation(), self.getLocation());
    }

    private static boolean nearbyThreat(Player player) {
        return player.getNearbyEntities(THREAT_RANGE, THREAT_RANGE, THREAT_RANGE).stream()
            .anyMatch(entity -> entity instanceof LivingEntity living && Bestiary.hostileTo(player, entity)
                && huntingMe(player, living));
    }
}
