package dev.minegoon.harness;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Location;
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
            int setupFeetY = (int) Math.floor(pos.get("y").getAsDouble());
            int liveFeetY = live.getBlockY();
            int anchorY = feetYForHarness(setupFeetY, liveFeetY);
            return new Location(live.getWorld(), x, anchorY, z);
        } catch (Exception ignored) {
            return live;
        }
    }

    /** Keeps trip-start X/Z; Y follows the helper when setup and live feet differ (post-carve). */
    static int feetYForHarness(int setupFeetY, int liveFeetY) {
        if (Math.abs(setupFeetY - liveFeetY) <= 1) {
            return liveFeetY;
        }
        if (liveFeetY < setupFeetY && setupFeetY - liveFeetY <= 4) {
            return liveFeetY;
        }
        return setupFeetY;
    }
}