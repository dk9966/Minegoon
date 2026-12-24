package dev.minegoon.harness;

import com.google.gson.JsonObject;
import dev.minegoon.world.Blocks;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Trip anchor for structural harness checks (matches carved-course stand, not stale setup Y). */
public final class HarnessAnchor {

    private HarnessAnchor() {
    }

    public static Location resolve(Player player, Path tripSetupFile) {
        Location live = player.getLocation();
        if (tripSetupFile == null || !Files.isRegularFile(tripSetupFile)) {
            return live;
        }
        try {
            JsonObject json = com.google.gson.JsonParser.parseString(Files.readString(tripSetupFile)).getAsJsonObject();
            if (!json.has("position")) {
                return live;
            }
            JsonObject pos = json.getAsJsonObject("position");
            double x = pos.get("x").getAsDouble();
            double z = pos.get("z").getAsDouble();
            int blockX = (int) Math.floor(x);
            int blockZ = (int) Math.floor(z);
            int setupFeetY = (int) Math.floor(pos.get("y").getAsDouble());
            int liveFeetY = live.getBlockY();
            boolean buried = setupFeetBuried(live.getWorld(), blockX, setupFeetY, blockZ);
            int anchorY = feetYForHarness(setupFeetY, liveFeetY, buried);
            return new Location(live.getWorld(), x, anchorY, z);
        } catch (Exception ignored) {
            return live;
        }
    }

    /** Keeps trip-start X/Z; Y follows the helper when setup and live feet differ (post-carve). */
    static int feetYForHarness(int setupFeetY, int liveFeetY) {
        return feetYForHarness(setupFeetY, liveFeetY, false);
    }

    /**
     * Keeps trip-start X/Z. When {@code setupPosBuried}, a low placeholder Y in solid ground is
     * replaced by the helper's live surface feet (within 16 blocks).
     */
    static int feetYForHarness(int setupFeetY, int liveFeetY, boolean setupPosBuried) {
        if (Math.abs(setupFeetY - liveFeetY) <= 1) {
            return liveFeetY;
        }
        if (liveFeetY < setupFeetY && setupFeetY - liveFeetY <= 4) {
            return liveFeetY;
        }
        if (setupPosBuried && Math.abs(liveFeetY - setupFeetY) <= 16) {
            return liveFeetY;
        }
        return setupFeetY;
    }

    /**
     * True when the feet and head cells at the trip-setup horizontal position are not standable
     * (e.g. a default Y written before spreadplayers snapped the bot to the surface).
     */
    static boolean setupFeetBuried(World world, int x, int setupFeetY, int z) {
        if (world == null) {
            return false;
        }
        return !cellPassableForBody(world, x, setupFeetY, z) || !cellPassableForBody(world, x, setupFeetY + 1, z);
    }

    private static boolean cellPassableForBody(World world, int x, int y, int z) {
        Material type = world.getBlockAt(x, y, z).getType();
        if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR) {
            return true;
        }
        try {
            return Blocks.passable(type);
        } catch (Throwable registryUnavailable) {
            return type.name().endsWith("_AIR");
        }
    }
}