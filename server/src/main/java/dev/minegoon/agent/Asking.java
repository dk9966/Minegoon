package dev.minegoon.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Questions the front desk put to a player about one request. While one is
 * open, their next line is read as the answer, with or without the helper's
 * name. At most two per request; after that the desk decides and says what it
 * assumed. A question left unanswered for two minutes is dropped. Times are
 * epoch milliseconds, passed in.
 */
public final class Asking {

    public static final int MOST = 2;
    private static final long OPEN_FOR = 2 * 60_000L;

    /** The request as first said, and what has been asked about it. */
    public record Open(String request, List<String> questions) {
    }

    private static final class Exchange {
        private final String request;
        private final List<String> questions = new ArrayList<>();
        private long heardAt;
        private long until;
        private boolean askedThisTurn;

        private Exchange(String request) {
            this.request = request;
        }
    }

    /** Keyed by player id; the console's requests have none. */
    private final Map<UUID, Exchange> exchanges = new HashMap<>();

    /** This player was asked something and has not answered yet. */
    public synchronized boolean awaits(UUID player, long now) {
        Exchange exchange = exchanges.get(player);
        return exchange != null && !exchange.questions.isEmpty() && now < exchange.until;
    }

    /**
     * A desk turn starts on this line: the answer to what is open, or else a
     * new request. Returns what was open, if anything.
     */
    public synchronized Optional<Open> hear(UUID player, String line, long now) {
        Exchange exchange = awaits(player, now) ? exchanges.get(player) : new Exchange(line);
        exchange.heardAt = now;
        exchange.askedThisTurn = false;
        exchanges.put(player, exchange);
        return exchange.questions.isEmpty() ? Optional.empty()
            : Optional.of(new Open(exchange.request, List.copyOf(exchange.questions)));
    }

    /** Asks about the request of this turn. False once {@link #MOST} have been asked. */
    public synchronized boolean ask(UUID player, String question) {
        Exchange exchange = exchanges.get(player);
        if (exchange == null || exchange.questions.size() >= MOST) {
            return false;
        }
        exchange.questions.add(question);
        exchange.until = exchange.heardAt + OPEN_FOR;
        exchange.askedThisTurn = true;
        return true;
    }

    /** A turn that asked nothing acted on the request or answered it, which closes it. */
    public synchronized void settle(UUID player) {
        if (exchanges.containsKey(player) && !exchanges.get(player).askedThisTurn) {
            exchanges.remove(player);
        }
    }
}
