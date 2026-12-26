package dev.minegoon.actions;

import dev.minegoon.world.path.Kit;
import java.util.function.BooleanSupplier;
import org.bukkit.entity.Player;

/** Refuses boat craft when {@link Mover} is on a local gather trip. */
public final class GuardingBoatwright implements Boatwright {

    private final Boatwright delegate;
    private final BooleanSupplier suppressed;

    public GuardingBoatwright(Boatwright delegate, BooleanSupplier suppressed) {
        this.delegate = delegate;
        this.suppressed = suppressed;
    }

    @Override
    public double ticks(Player player) {
        if (suppressed.getAsBoolean()) {
            return Kit.NO_BOAT;
        }
        return delegate.ticks(player);
    }

    @Override
    public boolean make() {
        if (suppressed.getAsBoolean()) {
            return false;
        }
        return delegate.make();
    }
}