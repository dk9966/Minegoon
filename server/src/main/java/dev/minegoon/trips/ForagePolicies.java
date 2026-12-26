package dev.minegoon.trips;

import java.util.Locale;

/** Limits on hunting for food during {@code recover} and {@link Gatherer#forage}. */
public final class ForagePolicies {

    public static final long MAX_FORAGE_MS = 45_000;
    /** No prey and no feet movement while roaming — leave the shore patch. */
    public static final long ROAM_STALL_MS = 25_000;

    private ForagePolicies() {
    }

    public static boolean openOceanBiome(String biomeKey) {
        if (biomeKey == null || biomeKey.isEmpty()) {
            return false;
        }
        String lower = biomeKey.toLowerCase(Locale.ROOT);
        return lower.contains("ocean") || lower.equals("deep_lukewarm_ocean") || lower.equals("deep_cold_ocean")
            || lower.equals("deep_frozen_ocean") || lower.equals("warm_ocean") || lower.equals("lukewarm_ocean")
            || lower.equals("cold_ocean") || lower.equals("frozen_ocean");
    }
}