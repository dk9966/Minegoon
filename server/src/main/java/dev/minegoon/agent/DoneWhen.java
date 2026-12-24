package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread;
import dev.minegoon.jobs.Inspector;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Structures;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World.Environment;
import org.bukkit.advancement.Advancement;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/**
 * Tells whether a plan's check holds in the game right now. A request from
 * the console has nobody to stand near, so near the asker means near where
 * the request was made.
 */
public final class DoneWhen {

    private static final int DELIVER_RADIUS = 8;

    private final MainThread main;
    private final Helper helper;
    private final Inspector inspector;
    private final Structures structures;
    private final SkillProgress progress;
    private final java.util.function.Supplier<BlockReader> live;

    public DoneWhen(MainThread main, Helper helper, Inspector inspector, Structures structures,
                    SkillProgress progress, java.util.function.Supplier<BlockReader> live) {
        this.main = main;
        this.helper = helper;
        this.inspector = inspector;
        this.structures = structures;
        this.progress = progress == null ? new SkillProgress() : progress;
        this.live = live == null ? () -> null : live;
    }

    public boolean met(Check check, Mission mission) {
        return switch (check.kind()) {
            case HAVE -> {
                ItemSet items = ItemSet.resolve(check.item()).orElse(null);
                if (items == null) {
                    yield false;
                }
                if (inspector.have(items) >= check.count()) {
                    yield true;
                }
                Location target = where(check.player(), mission);
                yield target != null && droppedNear(target, items) >= check.count();
            }
            case NEAR -> main.call(() -> {
                Player self = helper.player();
                Location target = where(check.player(), mission);
                return self != null && target != null && target.getWorld() != null
                    && target.getWorld().equals(self.getWorld())
                    && self.getLocation().distance(target) <= check.within();
            });
            case Y_AT_MOST -> main.call(() -> {
                Player self = helper.player();
                return self != null && check.yMax() != null && self.getLocation().getY() <= check.yMax();
            });
            case IN_DIMENSION -> main.call(() -> {
                Player self = helper.player();
                if (self == null || check.dimension() == null) {
                    return false;
                }
                String want = check.dimension().toLowerCase();
                Environment here = self.getWorld().getEnvironment();
                return switch (want) {
                    case "nether", "the_nether" -> here == Environment.NETHER;
                    case "the_end", "end" -> here == Environment.THE_END;
                    case "overworld" -> here == Environment.NORMAL;
                    default -> self.getWorld().getName().equalsIgnoreCase(check.dimension());
                };
            });
            case MILESTONE -> main.call(() -> milestoneMet(check.item(), mission));
        };
    }

    private boolean milestoneMet(String id, Mission mission) {
        if (id == null || id.isBlank()) {
            return false;
        }
        Player self = helper.player();
        if (self == null) {
            return false;
        }
        String key = id.toLowerCase(Locale.ROOT);
        Location home = mission.home();
        BlockReader world = live.get();
        Location feet = self.getLocation();
        int hx = home == null ? feet.getBlockX() : home.getBlockX();
        int hy = home == null ? feet.getBlockY() : home.getBlockY();
        int hz = home == null ? feet.getBlockZ() : home.getBlockZ();
        return switch (key) {
            case "deliver_logs" -> droppedNear(home, ItemSet.of(Material.OAK_LOG)) >= 4;
            case "bridge_gap", "gap_bridge" -> progress.bridgeSpansOverAir() >= 2
                && world != null && (GameplayMilestones.bridgeSpansOpenAir(world, hx, hy, hz)
                    || GameplayMilestones.bridgeSpansOpenAir(world, feet.getBlockX(), feet.getBlockY(),
                        feet.getBlockZ()));
            case "starter_shelter" -> progress.hollowShelterBuilt()
                && world != null && GameplayMilestones.starterShelterAround(world, hx, hy, hz, Material.OAK_PLANKS);
            case "crop_plot" -> progress.cropPlotsPlanted() >= 4
                && world != null && GameplayMilestones.cropPlotAround(world, hx, hy, hz);
            case "follow_anchor" -> GameplayMilestones.followEvidence(progress);
            case "hostile_cleared" -> false;
            case "ender_dragon", "end_kill_dragon" -> dragonSlain(self);
            case "stronghold" -> !structures.inSight(Set.of("stronghold")).isEmpty();
            case "nether_fortress" -> !structures.inSight(Set.of("nether_fortress")).isEmpty();
            case "nether", "nether_portal" -> self.getWorld().getEnvironment() == Environment.NETHER;
            default -> false;
        };
    }

    private static boolean dragonSlain(Player self) {
        Advancement advancement = Bukkit.getAdvancement(NamespacedKey.minecraft("end/kill_dragon"));
        return advancement != null && self.getAdvancementProgress(advancement).isDone();
    }

    private int droppedNear(Location at, ItemSet items) {
        if (at == null || at.getWorld() == null) {
            return 0;
        }
        int total = 0;
        for (Item dropped : at.getWorld().getNearbyEntitiesByType(Item.class, at, DELIVER_RADIUS)) {
            if (items.contains(dropped.getItemStack().getType())) {
                total += dropped.getItemStack().getAmount();
            }
        }
        return total;
    }

    private static Location where(String name, Mission mission) {
        String who = name == null || name.isBlank() ? mission.ownerName() : name;
        Player player = Bukkit.getPlayerExact(who);
        if (player != null) {
            return player.getLocation();
        }
        return mission.owner() == null ? mission.home() : null;
    }
}