package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import org.bukkit.Material;

/** Mined DESCEND steps must not target water or lava in the feet or head cell. */
public final class TunnelerStairLiquidPolicy {

    private TunnelerStairLiquidPolicy() {
    }

    public static boolean blocksStairDescend(BlockReader live, Pos nextFeet) {
        Material stand = live.type(nextFeet.x(), nextFeet.y(), nextFeet.z());
        Material head = live.type(nextFeet.x(), nextFeet.y() + 1, nextFeet.z());
        return liquid(stand) || liquid(head);
    }

    public static boolean liquid(Material type) {
        return type == Material.WATER || type == Material.LAVA || Blocks.water(type);
    }
}