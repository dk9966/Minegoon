package dev.minegoon.trips;

import dev.minegoon.actions.Crafter;

/** The trips and actions the helper's tools hand work to. */
public record Crew(Gatherer gatherer, Crafter crafter, Homecoming homecoming, Retreat retreat, Farmer farmer,
                   Filler filler, Sleeper sleeper, Fighter fighter, Prospector prospector) {
}
