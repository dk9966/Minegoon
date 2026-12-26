package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Placer;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Creeper;
import org.bukkit.Difficulty;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Getting away from monsters, and melee fighting with the game's own physics
 * when there is no getting away; {@link #defend} decides which. In a fight, every tick it aims, keeps its
 * distance, and swings only at full charge, the way strong players do:
 * <ul>
 * <li>Critical hits come from a real jump, landing the swing on the way down.</li>
 * <li>Otherwise it hits while sprinting for extra knockback, and sprints again
 *     straight after (a w-tap), so every grounded hit pushes.</li>
 * <li>While its sword recharges it strafes sideways inside 2.2 to 2.8 blocks.</li>
 * <li>The shield goes up against a drawn bow and between swings up close.</li>
 * <li>A creeper is hit once and backed away from, so it never swells in reach.
 *     One that hisses is outrun, or met with the shield up when too close.</li>
 * <li>A monster that a ledge or wall keeps out of reach is walked round to.</li>
 * <li>Calm endermen and neutral mobs are never started on; see {@link Bestiary}.</li>
 * </ul>
 * Timings follow https://minecraft.wiki/w/Melee_attack and /w/Shield.
 */
public final class Fighter {

    private static final double ENGAGE = 12;
    private static final double CLOSE = 4;
    private static final double REACH = 3.0;
    private static final double BAND_LOW = 2.2;
    private static final double BAND_HIGH = 2.8;
    private static final float READY = 0.9f;
    private static final float JUMP_AT = 0.55f;
    private static final double CREEPER_SAFE = 5;
    private static final double FLEE_HEALTH = 6;
    /** How far ahead a move is checked for a ledge or lava, and the drop a fight may step down. */
    private static final double PROBE = 0.8;
    private static final int FIGHT_DROP = 3;
    /** Closer than this a bow is put away for the sword. */
    private static final double BOW_MIN = 6;
    private static final int FULL_DRAW = 20;
    /** Ticks without getting closer before a monster counts as out of reach, worth a bow. */
    private static final int OUT_OF_REACH_TICKS = 60;
    private static final int MAX_TICKS = 20 * 90;
    private static final int STALLED_TICKS = 20 * 10;
    private static final double LOST = 32;
    /** Default stay-near-anchor radius while {@link #defend()} is clearing hostiles. */
    private static final int DEFAULT_DEFEND_LEASH = 16;
    /** Getaways and fights in one defence before the trip carries on. */
    private static final int MAX_ROUNDS = 8;
    /** Walks round to a monster the fight cannot reach straight on, before letting it go. */
    private static final int APPROACHES = 3;
    private static final double APPROACH_RANGE = 2;
    /** How far round the helper a group is counted before a fight. */
    private static final double GROUP = 16;
    /** How far a getaway goes, and how far every pursuer must be before it stops. */
    private static final int RUN = 24;
    private static final double CLEAR = 14;
    /** A mob still in reach after this long sprinting away keeps up, so running from it does not work. */
    private static final int KEEP_UP_TICKS = 40;
    /** Getaways from the same mob before one the helper beats is fought instead, since it keeps coming back. */
    private static final int SHAKE_OFF = 2;
    private static final int PILLAR = 2;
    private static final int HOLD_TICKS = 20 * 60;
    private static final int QUIET_TICKS = 20 * 3;
    /** Inside this, a hissing creeper cannot be outrun before it blows, so the shield faces it instead. */
    private static final double BLAST_CLOSE = 3.5;
    /** Ticks a creeper is backed away from after each hit, so it never gets a swell going in reach. */
    private static final int CREEPER_BACKOFF = 12;
    /** Swords and axes, best damage per second first, copper included. */
    private static final List<Material> WEAPONS = Arms.meleeBestFirst();

    /** How one fight went, for practice runs to score. */
    public record Tally(String target, boolean won, boolean died, boolean fled, int ticks, int swings, int hits,
                        int crits, int shots, double dealt, double taken) {
    }

    private final Body body;
    private final Mover mover;
    private volatile boolean engaged;
    private volatile boolean running;
    private volatile int escapes;
    /** How many getaways each mob still in the world has been run from. */
    private final Map<UUID, Integer> shaken = new ConcurrentHashMap<>();
    /** Blocks from trip spawn hostiles may be chased during {@link #defend()}; 0 means no zone leash. */
    private int zoneLeashRadius;

    public Fighter(Body body, Mover mover) {
        this.body = body;
        this.mover = mover;
    }

    /**
     * Limits how far {@link #defend()} and zone fights chase hostiles from {@link Helper#spawnPoint()}.
     * {@link #defend()} uses {@link #DEFAULT_DEFEND_LEASH} when this is still zero.
     */
    public void setZoneLeash(int blocks) {
        zoneLeashRadius = Math.max(0, blocks);
    }

    public void clearZoneLeash() {
        zoneLeashRadius = 0;
    }

    /** True while a fight has the helper's body. Reflexes stay out of the way. */
    public boolean engaged() {
        return engaged;
    }

    /** True while a getaway has the helper's body. Reflexes neither eat nor swing then, since both slow the sprint. */
    public boolean running() {
        return running;
    }

    /** How many times so far a group was too much to fight. Compare two readings to see if one came between. */
    public int escapes() {
        return escapes;
    }

    /**
     * Deals with whatever hostile is coming for the helper, most urgent first,
     * until none is. It runs: a sprinting player outpaces almost every mob,
     * and a fight spends health the trip needs. It fights only
     * <ul>
     * <li>a mob that keeps up with the run, or the most urgent one when there
     *     is no way to run. When the group is one it would not beat with a
     *     third of its health to spare, and all of it melee mobs that cannot
     *     climb, it stands on a two-block pillar and hits down at them instead;</li>
     * <li>a group it beats that it has already run from {@link #SHAKE_OFF}
     *     times, since that group follows it back to the work.</li>
     * </ul>
     * Worker thread.
     */
    public void defend() {
        int savedLeash = zoneLeashRadius;
        if (zoneLeashRadius <= 0) {
            zoneLeashRadius = DEFAULT_DEFEND_LEASH;
        }
        try {
            defendRounds();
        } finally {
            zoneLeashRadius = savedLeash;
        }
    }

    private void defendRounds() {
        for (int round = 0; round < MAX_ROUNDS; round++) {
            Odds odds = body.main().call(this::sizeUp);
            if (odds == null) {
                return;
            }
            boolean engage = (odds.wins() && odds.persistent())
                || body.main().call(() -> {
                    Player self = body.helper().player();
                    if (self == null) {
                        return false;
                    }
                    List<LivingEntity> hostiles = odds.foes().stream()
                        .map(Bukkit::getEntity)
                        .filter(entity -> entity instanceof LivingEntity living && !living.isDead())
                        .map(LivingEntity.class::cast)
                        .toList();
                    return DefendUnderFirePolicy.mustEngageNotFlee(self, hostiles);
                });
            UUID foe = engage ? odds.first() : getaway(odds);
            if (foe == null) {
                continue;
            }
            if (!odds.wins() && odds.pillar() && pillarUp()) {
                holdHigh();
                return;
            }
            Tally tally = fight(foe);
            if (tally.died() || tally.fled()) {
                return;
            }
            if (!tally.won()) {
                Odds again = body.main().call(this::sizeUp);
                if (again == null) {
                    return;
                }
            }
        }
    }

    /** True when no hostile worth defending against remains inside the zone leash. */
    public boolean zoneHostilesClear() {
        return body.main().call(() -> sizeUp() == null);
    }

    /**
     * The group after the helper, most urgent first, whether fighting all of it
     * is a win, and whether every one of them has been run from enough times.
     */
    private record Odds(List<UUID> foes, boolean wins, boolean persistent, boolean pillar, Vector away) {
        UUID first() {
            return foes.getFirst();
        }
    }

    /** Null when nothing is after the helper. Main thread. */
    private Odds sizeUp() {
        Player self = body.helper().player();
        if (self == null || self.isDead()) {
            return null;
        }
        Location at = self.getLocation();
        Location guard = defendAnchor();
        org.bukkit.World world = at.getWorld();
        List<LivingEntity> foes = self.getNearbyEntities(GROUP, 12, GROUP).stream()
            .filter(entity -> entity instanceof LivingEntity living && !living.isDead())
            .map(LivingEntity.class::cast)
            .filter(foe -> foe.getWorld().equals(world))
            .filter(foe -> Bestiary.hostileTo(self, foe)
                && (huntingMe(self, foe)
                || dev.minegoon.world.WorldLocations.distanceOrInfinite(at, foe.getLocation()) <= CLOSE))
            .filter(foe -> !guardZoneActive() || guard == null || guard.getWorld() == null
                || !foe.getWorld().equals(guard.getWorld())
                || dev.minegoon.world.WorldLocations.distanceOrInfinite(foe.getLocation(), guard) <= zoneLeashRadius)
            .filter(self::hasLineOfSight)
            .toList();
        if (foes.isEmpty()) {
            return null;
        }
        List<LivingEntity> ordered = Bestiary.order(self, foes);
        boolean shield = self.getInventory().contains(Material.SHIELD)
            || self.getInventory().getItemInOffHand().getType() == Material.SHIELD;
        boolean easy = self.getWorld().getDifficulty() == Difficulty.EASY;
        boolean armed = Arms.carryingMelee(self);
        boolean wins = armed && Bestiary.wins(Bestiary.strength(self),
            ordered.stream().map(Bestiary.Foe::of).toList(), shield, easy);
        if (!wins && DefendCloseQuartersPolicy.standAndFight(self, ordered, armed)) {
            wins = true;
        }
        boolean pillar = Placer.throwaways(self) >= 2 && !self.isInWater() && ordered.stream().noneMatch(foe -> {
            Bestiary.Kind kind = Bestiary.of(foe);
            return kind.climbs() || kind.tactic() != Bestiary.Tactic.MELEE;
        });
        Vector away = new Vector();
        for (LivingEntity foe : ordered) {
            away.add(at.toVector().subtract(foe.getLocation().toVector()).setY(0).normalize());
        }
        // A getaway must not run into a creeper the group left out, unseen or not yet after the helper.
        self.getNearbyEntities(GROUP, 12, GROUP).stream()
            .filter(entity -> entity instanceof Creeper creeper && !creeper.isDead() && !ordered.contains(creeper))
            .forEach(creeper -> away.add(at.toVector().subtract(creeper.getLocation().toVector()).setY(0)
                .normalize().multiply(2)));
        shaken.keySet().removeIf(id -> Bukkit.getEntity(id) == null);
        boolean persistent = ordered.stream()
            .allMatch(foe -> shaken.getOrDefault(foe.getUniqueId(), 0) >= SHAKE_OFF);
        return new Odds(ordered.stream().map(Entity::getUniqueId).toList(), wins, persistent, pillar, away);
    }

    /**
     * Sprints away from the group until nothing is after it within
     * {@link #CLEAR} blocks or it has gone {@link #RUN} blocks, and then
     * returns null. Otherwise it returns the mob to fight: one still in reach
     * after {@link #KEEP_UP_TICKS} of running, or the most urgent one when
     * there is no way to run. Worker thread.
     */
    private UUID getaway(Odds odds) {
        if (!odds.wins()) {
            escapes++;
        }
        odds.foes().forEach(foe -> shaken.merge(foe, 1, Integer::sum));
        Pos feet = mover.feet();
        Vector away = odds.away().lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : odds.away().normalize();
        int dirX = (int) Math.round(away.getX());
        int dirZ = (int) Math.round(away.getZ());
        if (dirX == 0 && dirZ == 0) {
            dirX = 1;
        }
        int run = guardZoneActive() ? leashRun(feet, dirX, dirZ, RUN) : RUN;
        int started = body.main().call(Bukkit::getCurrentTick);
        running = true;
        try {
            boolean ran = mover.walk(Goal.away(feet, dirX, dirZ, run), () -> {
                Ended ended = body.main().call(() -> ended(started));
                if (ended != null) {
                    throw ended;
                }
            });
            return ran ? null : odds.first();
        } catch (Ended ended) {
            return ended.foe;
        } finally {
            running = false;
        }
    }

    /** How a getaway that began on tick {@code started} is over, or null while it goes on. Main thread. */
    private Ended ended(int started) {
        Player self = body.helper().player();
        if (self == null || clear()) {
            return new Ended(null);
        }
        if (Bukkit.getCurrentTick() - started < KEEP_UP_TICKS) {
            return null;
        }
        return self.getNearbyEntities(REACH + 1, REACH + 1, REACH + 1).stream()
            .filter(entity -> entity instanceof LivingEntity foe && !(foe instanceof Creeper) && !foe.isDead()
                && huntingMe(self, foe) && reach(self, foe) <= REACH)
            .findFirst()
            .map(foe -> new Ended(foe.getUniqueId()))
            .orElse(null);
    }

    /** Ends a getaway: clear of every pursuer when {@code foe} is null, otherwise caught by that mob. */
    private static final class Ended extends RuntimeException {
        private final UUID foe;

        Ended(UUID foe) {
            super(null, null, false, false);
            this.foe = foe;
        }
    }

    /** Nothing after the helper within {@link #CLEAR} blocks. Main thread. */
    private boolean clear() {
        Player self = body.helper().player();
        return self == null || self.getNearbyEntities(CLEAR, CLEAR / 2, CLEAR).stream()
            .noneMatch(entity -> Bestiary.hostileTo(self, entity) && huntingMe(self, entity));
    }

    private boolean pillarUp() {
        Pos feet = mover.feet();
        return mover.walk(Goal.near(feet.offset(0, PILLAR, 0), 0.5), Checkpoint.NONE);
    }

    /**
     * On a pillar: stands still with sneak held so it never steps off, hits
     * whatever comes within reach below, and keeps the shield up between
     * swings. Done when nothing has been after it for a few seconds.
     */
    private void holdHigh() {
        engaged = true;
        try {
            int quiet = 0;
            for (int tick = 0; tick < HOLD_TICKS && quiet < QUIET_TICKS; tick++) {
                boolean busy = body.main().tick(() -> {
                    Player self = body.helper().player();
                    if (self == null || self.isDead()) {
                        return false;
                    }
                    arm(self);
                    body.helper().drive(new Controls(0, 0, false, false, true));
                    Optional<LivingEntity> near = self.getNearbyEntities(REACH + 1, REACH + 2, REACH + 1).stream()
                        .filter(entity -> entity instanceof LivingEntity living && !living.isDead()
                            && Bestiary.hostileTo(self, entity))
                        .map(LivingEntity.class::cast)
                        .filter(foe -> reach(self, foe) <= REACH && self.hasLineOfSight(foe))
                        .min(Comparator.comparingDouble(foe -> reach(self, foe)));
                    if (near.isPresent()) {
                        LivingEntity foe = near.get();
                        Location eye = self.getEyeLocation();
                        Vector to = foe.getBoundingBox().getCenter().subtract(eye.toVector());
                        FakePlayer.face(self, (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ())),
                            (float) -Math.toDegrees(Math.atan2(to.getY(), Math.hypot(to.getX(), to.getZ()))));
                        if (self.getAttackCooldown() >= READY) {
                            lowerShield(self);
                            self.attack(foe);
                            self.swingMainHand();
                        } else if (self.getInventory().getItemInOffHand().getType() == Material.SHIELD
                            && !self.isHandRaised()) {
                            self.startUsingItem(EquipmentSlot.OFF_HAND);
                        }
                    }
                    return !clear();
                });
                quiet = busy ? 0 : quiet + 1;
            }
        } finally {
            body.main().run(() -> {
                Player self = body.helper().player();
                if (self != null) {
                    lowerShield(self);
                }
            });
            engaged = false;
        }
    }

    /** Fights one creature until it dies, the helper dies or flees, or it gets away. Worker thread. */
    public Tally fight(UUID target) {
        boolean dragon = body.main().call(() -> {
            Entity entity = Bukkit.getEntity(target);
            return entity != null && entity.getType() == EntityType.ENDER_DRAGON;
        });
        if (dragon) {
            breakEndCrystals();
        }
        int rounds = dragon ? 16 : 1;
        Tally last = null;
        for (int round = 0; round < rounds; round++) {
            last = fightOnce(target);
            if (last.won() || last.died() || last.fled()) {
                return last;
            }
            boolean alive = body.main().call(() -> {
                Entity entity = Bukkit.getEntity(target);
                return entity instanceof LivingEntity living && !living.isDead();
            });
            if (!alive) {
                return new Tally(last.target(), true, false, false, last.ticks(), last.swings(), last.hits(),
                    last.crits(), last.shots(), last.dealt(), last.taken());
            }
        }
        return last;
    }

    /** Destroy healing crystals with a bow from the ground; never pillar to the bedrock cage. */
    private void breakEndCrystals() {
        Pos feet = mover.feet();
        if (feet.y() > 95) {
            body.main().sleep(40);
        }
        for (int pass = 0; pass < 24; pass++) {
            List<UUID> crystals = body.main().call(() -> body.player().getNearbyEntities(80, 80, 80).stream()
                .filter(EnderCrystal.class::isInstance)
                .filter(entity -> !entity.isDead())
                .map(Entity::getUniqueId)
                .toList());
            if (crystals.isEmpty()) {
                return;
            }
            for (UUID crystal : crystals) {
                fightOnce(crystal);
                body.main().sleep(8);
            }
        }
    }

    private Tally fightOnce(UUID target) {
        Duel duel = body.main().call(() -> new Duel(target));
        engaged = true;
        try {
            int approaches = 0;
            for (Beat beat = body.main().tick(duel::tick); beat != Beat.OVER; beat = body.main().tick(duel::tick)) {
                if (beat == Beat.CLOSE_IN && (++approaches > APPROACHES || !closeIn(duel))) {
                    break;
                }
            }
        } finally {
            body.main().run(duel::end);
            engaged = false;
        }
        return duel.tally();
    }

    /**
     * Walks a planned route toward a monster that a ledge or a wall keeps out of
     * reach, and is back in the fight as soon as it is close. Reflexes have the
     * body on the way. False when there is no way there. Worker thread.
     */
    private boolean closeIn(Duel duel) {
        Pos at = body.main().call(duel::enemyFeet);
        if (at == null) {
            return true;
        }
        engaged = false;
        try {
            return mover.walk(Goal.near(at, APPROACH_RANGE), () -> {
                if (body.main().call(duel::close)) {
                    throw new Close();
                }
            });
        } catch (Close close) {
            return true;
        } finally {
            engaged = true;
        }
    }

    /** Ends a walk toward a monster once it is close enough to fight. */
    private static final class Close extends RuntimeException {
        Close() {
            super(null, null, false, false);
        }
    }

    /** What a fight does after a tick: carry on, walk round to the monster, or stop. */
    private enum Beat { ON, CLOSE_IN, OVER }

    /**
     * Another creeper closing in during a fight: the fight is dropped so the
     * group is weighed again with the creeper first, and a hissing one is
     * dodged. Nothing else in a fight watches it.
     */
    private static boolean creeperComing(Player self, LivingEntity enemy) {
        double near = CREEPER_SAFE + 2;
        return self.getNearbyEntities(near, near, near).stream()
            .anyMatch(entity -> entity instanceof Creeper creeper && !creeper.isDead()
                && !creeper.getUniqueId().equals(enemy.getUniqueId())
                && (creeper.getFuseTicks() > 0 || huntingMe(self, creeper)));
    }

    private static boolean huntingMe(Player self, Entity entity) {
        return entity instanceof Mob mob && mob.getTarget() != null
            && mob.getTarget().getUniqueId().equals(self.getUniqueId());
    }

    private Location defendAnchor() {
        return body.helper().spawnPoint();
    }

    private int leashRun(Pos feet, int dirX, int dirZ, int want) {
        Location anchor = defendAnchor();
        if (anchor == null || anchor.getWorld() == null) {
            return want;
        }
        double max = leashStayDistance();
        double dx = dirX;
        double dz = dirZ;
        double len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            return want;
        }
        dx /= len;
        dz /= len;
        double ax = anchor.getX();
        double az = anchor.getZ();
        double fx = feet.x() + 0.5;
        double fz = feet.z() + 0.5;
        double dist = Math.hypot(fx - ax, fz - az);
        int allowed = (int) Math.floor(Math.max(0, max - dist));
        return Math.min(want, Math.max(1, allowed));
    }

    private boolean beyondLeash(Player self) {
        if (!guardZoneActive()) {
            return false;
        }
        Location anchor = defendAnchor();
        return anchor != null && anchor.getWorld() != null && anchor.getWorld().equals(self.getWorld())
            && self.getLocation().distance(anchor) > zoneLeashRadius;
    }

    private double leashStayDistance() {
        return Math.max(4, zoneLeashRadius - 2);
    }

    /** Walks back within {@code within} blocks of the defend anchor when a zone leash is active. */
    public void returnNearDefendAnchor(double within, Checkpoint checkpoint) {
        if (!guardZoneActive()) {
            return;
        }
        Location anchor = defendAnchor();
        if (anchor == null || anchor.getWorld() == null) {
            return;
        }
        Pos goal = Pos.of(anchor);
        if (mover.feet().distanceSquared(goal) > within * within) {
            if (!mover.walk(Goal.near(goal, within), checkpoint)) {
                throw new ActionFailed("could not return within " + within + " blocks of the defend anchor");
            }
        }
    }

    private boolean guardZoneActive() {
        return zoneLeashRadius > 0 && defendAnchor() != null;
    }

    /** One fight's state. Every method runs on the main thread. */
    private final class Duel {
        private final UUID target;
        private final String name;
        private int ticks;
        private int swings;
        private int hits;
        private int crits;
        private int shots;
        private int drawn;
        private double dealt;
        private double taken;
        private double lastHealth;
        private double enemyHealth = Double.NaN;
        private double closest = Double.MAX_VALUE;
        private int sinceCloser;
        private int strafe = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        private int strafeLeft = strafeTime();
        private int backoff;
        private boolean won;
        private boolean died;
        private boolean fled;

        Duel(UUID target) {
            this.target = target;
            Entity entity = Bukkit.getEntity(target);
            this.name = entity == null ? "nothing" : entity.getType().getKey().value();
            Player self = body.player();
            this.lastHealth = self.getHealth();
            arm(self);
        }

        Beat tick() {
            Player self = body.helper().player();
            if (self == null || self.isDead()) {
                died = true;
                return Beat.OVER;
            }
            if (beyondLeash(self)) {
                fled = true;
                return Beat.OVER;
            }
            taken += Math.max(0, lastHealth - self.getHealth());
            lastHealth = self.getHealth();
            if (!(Bukkit.getEntity(target) instanceof LivingEntity enemy) || enemy.isDead() || !enemy.isValid()) {
                won = true;
                return Beat.OVER;
            }
            if (enemy.getHealth() < enemyHealth) {
                dealt += enemyHealth - enemy.getHealth();
            }
            enemyHealth = enemy.getHealth();
            double reach = reach(self, enemy);
            double lost = enemy instanceof EnderDragon ? 128 : LOST;
            if (++ticks > MAX_TICKS || reach > lost) {
                return Beat.OVER;
            }
            if (stalled(reach) && !canShoot(self, enemy)) {
                closest = Double.MAX_VALUE;
                sinceCloser = 0;
                return Beat.CLOSE_IN;
            }
            if (self.getHealth() <= FLEE_HEALTH && !(enemy instanceof Creeper)) {
                return flee(self, enemy) ? Beat.ON : Beat.OVER;
            }
            if (creeperComing(self, enemy)) {
                return Beat.OVER;
            }
            aim(self, enemy);
            boolean ready = self.getAttackCooldown() >= READY;
            boolean inReach = reach <= REACH;

            if (shoot(self, enemy, reach)) {
                return Beat.ON;
            }
            if (enemy instanceof Creeper creeper) {
                if (creeper.getFuseTicks() > 0) {
                    if (reach < BLAST_CLOSE && raiseShield(self)) {
                        body.helper().drive(steer(self, new Controls(-1, 0, false, false)));
                        return Beat.ON;
                    }
                    return flee(self, enemy) ? Beat.ON : Beat.OVER;
                }
                if (backoff > 0) {
                    backoff--;
                    lowerShield(self);
                    body.helper().drive(steer(self, new Controls(-1, strafe, false, false)));
                    return Beat.ON;
                }
            }
            weapon(self, enemy);
            if (inReach && ready) {
                hit(self, enemy, !(enemy instanceof Creeper) && FakePlayer.falling(self));
                if (enemy instanceof Creeper) {
                    backoff = CREEPER_BACKOFF;
                }
            }
            guard(self, enemy, reach, ready);
            body.helper().drive(steer(self, move(self, enemy, reach, ready)));
            return Beat.ON;
        }

        /** Where the monster stands, or null when it is gone. */
        Pos enemyFeet() {
            return Bukkit.getEntity(target) instanceof LivingEntity enemy && !enemy.isDead()
                ? Pos.standing(enemy.getLocation()) : null;
        }

        /** The monster is gone, or near enough to fight straight on. */
        boolean close() {
            Player self = body.helper().player();
            return self == null || !(Bukkit.getEntity(target) instanceof LivingEntity enemy) || enemy.isDead()
                || reach(self, enemy) <= CLOSE;
        }

        /**
         * Against a skeleton or a creeper at range, or anything out of reach, draws
         * a bow to full and looses with the drop of the arrow allowed for, once the
         * arrow's whole flight is clear. False when the fight is a sword fight this tick.
         */
        private boolean shoot(Player self, LivingEntity enemy, double reach) {
            boolean ranged = canShoot(self, enemy)
                && (enemy instanceof EnderCrystal
                    || enemy.getType() == EntityType.ENDER_DRAGON && reach >= BOW_MIN
                    || reach >= BOW_MIN && (enemy instanceof AbstractSkeleton || enemy instanceof Creeper)
                    || reach > REACH && sinceCloser > OUT_OF_REACH_TICKS);
            if (!ranged) {
                if (self.getInventory().getItemInMainHand().getType() == Material.BOW) {
                    self.clearActiveItem();
                    drawn = 0;
                    arm(self);
                }
                return false;
            }
            if (self.getInventory().getItemInMainHand().getType() != Material.BOW) {
                lowerShield(self);
                Hands.hold(self, Material.BOW);
            }
            if (!self.hasActiveItem()) {
                self.startUsingItem(EquipmentSlot.HAND);
                drawn = 0;
            }
            Location eye = self.getEyeLocation();
            Vector to = enemy.getBoundingBox().getCenter().subtract(eye.toVector());
            double flight = Ballistics.ticks(Math.hypot(to.getX(), to.getZ()));
            to.add(enemy.getVelocity().clone().setY(0).multiply(flight));
            double distance = Math.hypot(to.getX(), to.getZ());
            double yaw = Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
            double pitch = Ballistics.pitch(distance, to.getY());
            FakePlayer.face(self, (float) yaw, (float) pitch);
            if (++drawn >= FULL_DRAW && clearShot(self, eye, yaw, pitch, distance)) {
                FakePlayer.release(self);
                shots++;
                drawn = 0;
            }
            body.helper().drive(steer(self, new Controls(0, strafe, false, false)));
            return true;
        }

        private static boolean canShoot(Player self, LivingEntity enemy) {
            return self.getInventory().contains(Material.BOW) && self.getInventory().contains(Material.ARROW)
                && self.hasLineOfSight(enemy);
        }

        /** An axe against a raised shield, since it knocks the shield out for five seconds; otherwise the sword. */
        private void weapon(Player self, LivingEntity enemy) {
            Material held = self.getInventory().getItemInMainHand().getType();
            boolean shielded = enemy instanceof HumanEntity human && human.isBlocking();
            if (!shielded && Tag.ITEMS_AXES.isTagged(held)) {
                arm(self);
                return;
            }
            if (!shielded || Tag.ITEMS_AXES.isTagged(held)) {
                return;
            }
            for (Material axe : WEAPONS) {
                if (Tag.ITEMS_AXES.isTagged(axe) && Hands.hold(self, axe)) {
                    return;
                }
            }
        }

        /** Drops the parts of a move that would take the helper off a ledge or into lava; strafes the other way instead. */
        private Controls steer(Player self, Controls wanted) {
            wanted = clampLeash(self, wanted);
            float side = wanted.strafe();
            if (side != 0 && !CombatMoves.safeStep(self, 0, side)) {
                side = CombatMoves.safeStep(self, 0, -side) ? -side : 0;
                strafe = side > 0 ? 1 : side < 0 ? -1 : strafe;
            }
            float forward = wanted.forward() != 0 && !CombatMoves.safeStep(self, wanted.forward(), 0) ? 0
                : wanted.forward();
            return new Controls(forward, side, wanted.jump(), wanted.sprint() && forward > 0);
        }

        private Controls clampLeash(Player self, Controls wanted) {
            if (!guardZoneActive()) {
                return wanted;
            }
            Location anchor = defendAnchor();
            if (anchor == null || !anchor.getWorld().equals(self.getWorld())) {
                return wanted;
            }
            double max = leashStayDistance();
            double dist = horizontalDistance(self, anchor);
            if (dist > max) {
                return towardAnchor(self, anchor);
            }
            if (dist >= max && wanted.forward() < 0) {
                return towardAnchor(self, anchor);
            }
            return wanted;
        }

        private Controls towardAnchor(Player self, Location anchor) {
            Vector to = anchor.toVector().subtract(self.getLocation().toVector()).setY(0);
            if (to.lengthSquared() < 1e-6) {
                return new Controls(0, 0, false, false);
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
            FakePlayer.face(self, yaw, 0);
            return new Controls(1, 0, false, true);
        }

        private static double horizontalDistance(Player self, Location anchor) {
            double dx = self.getLocation().getX() - anchor.getX();
            double dz = self.getLocation().getZ() - anchor.getZ();
            return Math.hypot(dx, dz);
        }

        /** A crit when falling; otherwise a sprinting hit for knockback. */
        private void hit(Player self, LivingEntity enemy, boolean crit) {
            lowerShield(self);
            self.setSprinting(!crit);
            double before = enemy.getHealth();
            self.attack(enemy);
            self.swingMainHand();
            swings++;
            double done = before - (enemy.isDead() ? 0 : enemy.getHealth());
            if (done > 0) {
                hits++;
                dealt += done;
                crits += crit ? 1 : 0;
            }
            enemyHealth = enemy.getHealth();
        }

        /** Shield up against a drawn bow, and up close while the sword recharges. */
        private void guard(Player self, LivingEntity enemy, double reach, boolean ready) {
            if (self.getInventory().getItemInOffHand().getType() != Material.SHIELD) {
                return;
            }
            boolean arrow = enemy instanceof AbstractSkeleton && enemy.isHandRaised() && reach > REACH;
            boolean melee = !(enemy instanceof AbstractSkeleton) && !(enemy instanceof Creeper)
                && reach < BAND_HIGH && !ready && FakePlayer.grounded(self);
            if (arrow || melee) {
                if (!self.isHandRaised()) {
                    self.startUsingItem(EquipmentSlot.OFF_HAND);
                }
            } else {
                lowerShield(self);
            }
        }

        /**
         * Closes in when far, backs off when too close, strafes in between. Jumps
         * just before the sword is charged so the next swing lands on the way down.
         */
        private Controls move(Player self, LivingEntity enemy, double reach, boolean ready) {
            if (--strafeLeft <= 0) {
                strafe = -strafe;
                strafeLeft = strafeTime();
            }
            boolean blocked = FakePlayer.bumped(self) && FakePlayer.grounded(self);
            boolean shielding = self.isHandRaised();
            if (!ready && self.hasCooldown(Material.SHIELD) && reach < REACH + 1) {
                return new Controls(-1, strafe, blocked, false);
            }
            if (reach > BAND_HIGH) {
                float side = enemy instanceof AbstractSkeleton ? strafe : 0;
                return new Controls(1, side, sprintJump(self), !shielding);
            }
            if (reach < BAND_LOW) {
                return new Controls(-0.6f, strafe, blocked, false);
            }
            return new Controls(0, strafe, blocked || critJump(self, enemy, reach), false);
        }

        /** Closing in is a sprint-jump: held where the ceiling is open, tapped under a two-block ceiling. */
        private boolean sprintJump(Player self) {
            return FakePlayer.grounded(self) && (headroom(self) || self.getTicksLived() % 3 == 0);
        }

        private boolean critJump(Player self, LivingEntity enemy, double reach) {
            return !(enemy instanceof Creeper) && reach <= REACH + 0.5 && FakePlayer.grounded(self)
                && self.getAttackCooldown() >= JUMP_AT && self.getAttackCooldown() < READY && headroom(self);
        }

        private boolean flee(Player self, LivingEntity enemy) {
            lowerShield(self);
            Vector away = self.getLocation().toVector().subtract(enemy.getLocation().toVector()).setY(0);
            if (away.lengthSquared() < 1e-6) {
                away = new Vector(1, 0, 0);
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-away.getX(), away.getZ()));
            FakePlayer.face(self, yaw, 0);
            body.helper().drive(steer(self, new Controls(1, 0, sprintJump(self), true)));
            if (reach(self, enemy) > ENGAGE) {
                fled = true;
                return false;
            }
            return true;
        }

        /** Turns to the enemy's chest, at once. */
        private void aim(Player self, LivingEntity enemy) {
            Location eye = self.getEyeLocation();
            BoundingBox box = enemy.getBoundingBox();
            Vector to = box.getCenter().subtract(eye.toVector());
            double wantYaw = Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
            double wantPitch = -Math.toDegrees(Math.atan2(to.getY(), Math.hypot(to.getX(), to.getZ())));
            FakePlayer.face(self, (float) wantYaw, (float) wantPitch);
        }

        private boolean stalled(double reach) {
            if (reach < closest - 0.25) {
                closest = reach;
                sinceCloser = 0;
                return false;
            }
            return reach > REACH && ++sinceCloser > STALLED_TICKS;
        }

        void end() {
            Player self = body.helper().player();
            if (self != null && !self.isDead()) {
                lowerShield(self);
                self.setSprinting(false);
            }
        }

        Tally tally() {
            return new Tally(name, won, died, fled, ticks, swings, hits, crits, shots, dealt, taken);
        }
    }

    /**
     * The best sword or axe for a fight, into the main hand. With neither, bare
     * hands — never a pickaxe, shovel, or hoe, which only wear out for tiny damage.
     * Main thread.
     */
    public static boolean wield(Player self) {
        if (Arms.carryingMelee(self)) {
            return Arms.holdBestMelee(self);
        }
        return Arms.holdForHunt(self);
    }

    /** The best weapon in hand and a shield in the off hand, if the helper has them. */
    static void arm(Player self) {
        wield(self);
        PlayerInventory inventory = self.getInventory();
        if (inventory.getItemInOffHand().getType() == Material.SHIELD) {
            return;
        }
        if (Tag.ITEMS_PICKAXES.isTagged(inventory.getItemInOffHand().getType())) {
            int empty = inventory.firstEmpty();
            if (empty >= 0) {
                inventory.setItem(empty, inventory.getItemInOffHand());
                inventory.setItemInOffHand(null);
            }
        }
        int slot = inventory.first(Material.SHIELD);
        if (slot >= 0) {
            ItemStack shield = inventory.getItem(slot);
            inventory.setItem(slot, inventory.getItemInOffHand());
            inventory.setItemInOffHand(shield);
        }
    }

    /** Shield up in the off hand, toward wherever the eyes face. False when there is no shield. */
    static boolean raiseShield(Player self) {
        arm(self);
        if (self.getInventory().getItemInOffHand().getType() != Material.SHIELD) {
            return false;
        }
        if (!self.isHandRaised()) {
            self.startUsingItem(EquipmentSlot.OFF_HAND);
        }
        return true;
    }

    public static void lowerShield(Player self) {
        if (self.isHandRaised()) {
            self.clearActiveItem();
        }
    }

    /** Reach is measured from the eyes to the nearest point of the target's box, as the game does. */
    private static double reach(Player self, LivingEntity enemy) {
        Vector eye = self.getEyeLocation().toVector();
        BoundingBox box = enemy.getBoundingBox();
        double dx = Math.max(0, Math.max(box.getMinX() - eye.getX(), eye.getX() - box.getMaxX()));
        double dy = Math.max(0, Math.max(box.getMinY() - eye.getY(), eye.getY() - box.getMaxY()));
        double dz = Math.max(0, Math.max(box.getMinZ() - eye.getZ(), eye.getZ() - box.getMaxZ()));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Nothing solid in the way of an arrow loosed this way, over its whole curve. */
    private static boolean clearShot(Player self, Location eye, double yaw, double pitch, double distance) {
        World world = self.getWorld();
        double dx = -Math.sin(Math.toRadians(yaw));
        double dz = Math.cos(Math.toRadians(yaw));
        return Ballistics.clear(Math.toRadians(-pitch), distance, (along, height) -> Blocks.passable(world.getType(
            (int) Math.floor(eye.getX() + dx * along), (int) Math.floor(eye.getY() + height),
            (int) Math.floor(eye.getZ() + dz * along))));
    }

    /** The ground a step that way lands on is there, at most {@link #FIGHT_DROP} down, and not burning. */
    private static boolean safe(Player self, float forward, float strafe) {
        Location at = self.getLocation();
        double yaw = Math.toRadians(at.getYaw());
        double dx = strafe * Math.cos(yaw) - forward * Math.sin(yaw);
        double dz = forward * Math.cos(yaw) + strafe * Math.sin(yaw);
        double length = Math.hypot(dx, dz);
        if (length == 0) {
            return true;
        }
        World world = self.getWorld();
        int x = (int) Math.floor(at.getX() + dx / length * PROBE);
        int z = (int) Math.floor(at.getZ() + dz / length * PROBE);
        int y = at.getBlockY();
        dev.minegoon.world.BlockReader live = dev.minegoon.world.BlockReader.live(world);
        if (!CombatMoves.combatStepClearOfLava(live, at.getBlockX(), y, at.getBlockZ(), x, y, z)) {
            return false;
        }
        if (!CombatMoves.combatDropSafe(live, x, y, z)) {
            return false;
        }
        for (int down = 1; down <= FIGHT_DROP + 1; down++) {
            Material below = world.getType(x, y - down, z);
            if (Blocks.harmful(below)) {
                return false;
            }
            if (!Blocks.passable(below) || Blocks.water(below)) {
                return true;
            }
        }
        return false;
    }

    private static boolean headroom(Player self) {
        Location at = self.getLocation();
        return Blocks.passable(at.getWorld().getBlockAt(at.getBlockX(), at.getBlockY() + 2, at.getBlockZ()).getType());
    }

    private static int strafeTime() {
        return ThreadLocalRandom.current().nextInt(12, 28);
    }
}
