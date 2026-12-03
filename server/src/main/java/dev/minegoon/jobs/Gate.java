package dev.minegoon.jobs;

import dev.minegoon.trips.Lender;
import java.util.List;
import java.util.Set;

/**
 * Where the foreman's standing rules are decided before they run. A rule says
 * what is going on and what it could do, first what it would do on its own;
 * the gate picks one. With no model, the first option always runs.
 */
public interface Gate {

    /** One thing a rule could do, and what the helper says when it does it. Blank says nothing. */
    record Option(String id, String label, String say) {
    }

    /**
     * A rule's question about one task. {@code gear} names the kinds of gear
     * it is about, which the gate may try to borrow or take from a chest;
     * empty for every other rule.
     */
    record Proposal(Task task, String situation, List<Option> options, Set<Lender.Kind> gear) {

        public Proposal {
            if (options.isEmpty()) {
                throw new IllegalArgumentException("a proposal needs an option");
            }
            options = List.copyOf(options);
            gear = Set.copyOf(gear);
        }

        public Proposal(Task task, String situation, List<Option> options) {
            this(task, situation, options, Set.of());
        }

        public Option fallback() {
            return options.getFirst();
        }

        /** The option with this id, or the fallback when there is none. */
        public Option option(String id) {
            return options.stream().filter(option -> option.id().equals(id)).findFirst().orElse(fallback());
        }
    }

    /** The option picked, and a line to say in place of the option's own, or null to say that. */
    record Choice(String option, String say) {
    }

    Choice decide(Proposal proposal);

    Gate AUTO = proposal -> new Choice(proposal.fallback().id(), null);
}
