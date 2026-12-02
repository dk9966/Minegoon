package dev.minegoon.trips;

/**
 * Keeps the helper safe and on time around each tool call a mission makes.
 * A call ends early at its next check between moves: when a player adds to
 * the request, or when it has run longer than one call should, so the model
 * gets a say before the work goes on.
 */
public interface Guard {

    /** One tick of standing guard while the model thinks: fights off what attacks, and heals. */
    void standGuard();

    /** A tool call starts, and may run for {@code limitMillis}. */
    void startCall(long limitMillis);

    /** The tool call is over. Returns what the helper did on its own since the last call ended, or empty. */
    String endCall();

    /** Ends the running tool call at its next check, saying why. */
    void recall(String reason);
}
