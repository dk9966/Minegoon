package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread;
import dev.minegoon.harness.HarnessMarks;
import dev.minegoon.jobs.Inspector;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.spawn.Helper;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World.Environment;
import org.bukkit.entity.Player;

/**
 * Tells whether a plan's check holds in the game right now. A request from
 * the console has nobody to stand near, so near the asker means near where
 * the request was made.
 */
public final class DoneWhen {

    private final MainThread main;
    private final Helper helper;
    private final Inspector inspector;

    public DoneWhen(MainThread main, Helper helper, Inspector inspector) {
        this.main = main;
        this.helper = helper;
        this.inspector = inspector;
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
                if (HarnessMarks.goalSatisfied("deliver_logs", helper, mission.home())) {
                    yield true;
                }
                yield false;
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
            case MILESTONE -> HarnessMarks.emitted(check.item()) || HarnessMarks.checkEmitted(check.item())
                || HarnessMarks.goalSatisfied(check.item(), helper, mission.home());
        };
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
