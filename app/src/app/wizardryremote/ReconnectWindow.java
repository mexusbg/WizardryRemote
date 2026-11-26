package app.wizardryremote;

/** Monotonic, bounded retry schedule for a paired TV waking from standby. */
final class ReconnectWindow {
    static final long DURATION_MS = 5 * 60_000L;
    static final long FREQUENT_MS = 2 * 60_000L;
    private long started;
    private boolean active;

    void start(long now) { started = now; active = true; }
    void stop() { active = false; }
    boolean active() { return active; }
    long remaining(long now) { return active ? Math.max(0, DURATION_MS - Math.max(0, now - started)) : 0; }
    long nextDelay(long now) {
        long remaining = remaining(now);
        if (remaining == 0) return -1;
        long delay = now - started < FREQUENT_MS ? 2_500 : 15_000;
        // Do not schedule a final attempt at or beyond the deadline.
        return delay < remaining ? delay : -1;
    }
}
