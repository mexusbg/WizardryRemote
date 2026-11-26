package app.wizardryremote;

/** A short-lived frame of relative input. Never replay a trail of stale movement. */
final class MotionBuffer {
    private static final long MAX_AGE_MS = 80;
    private int x, y, scroll;
    private long started;

    void add(int dx, int dy, int amount, long now) {
        if (pending() && now - started > MAX_AGE_MS) clear();
        if (!pending()) started = now;
        x = clamp(x + clamp(dx, 180), 180);
        y = clamp(y + clamp(dy, 180), 180);
        scroll = clamp(scroll + clamp(amount, 120), 120);
    }

    boolean pending() { return x != 0 || y != 0 || scroll != 0; }

    int[] take(long now) {
        int[] frame = now - started > MAX_AGE_MS ? new int[3] : new int[]{x, y, scroll};
        clear();
        return frame;
    }

    void clear() { x = y = scroll = 0; started = 0; }

    private static int clamp(int value, int limit) { return Math.max(-limit, Math.min(limit, value)); }
}
