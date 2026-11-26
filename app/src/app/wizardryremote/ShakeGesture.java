package app.wizardryremote;

/** A deliberate back-and-forth shake, rather than a pickup or pair of jolts. */
final class ShakeGesture {
    private double minimumAcceleration = 9.0; // balanced; m/s² after gravity removal
    private static final int REQUIRED_IMPULSES = 4;
    private static final long MIN_REVERSAL_MS = 60;
    private static final long MAX_REVERSAL_MS = 350;
    private static final long MAX_SEQUENCE_MS = 1000;
    private boolean initialized;
    private double gx, gy, gz, px, py, pz;
    private int impulses;
    private long started, previous, sequenceStarted, peak, cooldown;

    void reset() { initialized = false; impulses = 0; cooldown = 0; }

    void strength(String value) {
        double threshold = "gentle".equals(value) ? 6.5 : "firm".equals(value) ? 12.0 : 9.0;
        if (minimumAcceleration == threshold) return;
        minimumAcceleration = threshold;
        reset();
    }

    boolean sample(double x, double y, double z, long now) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return false;
        if (initialized && now <= previous) return false;
        if (!initialized || now - previous > 200) {
            initialized = true;
            gx = x; gy = y; gz = z; started = previous = now;
            impulses = 0;
            return false;
        }
        // Requested Android sensor rates are hints. The Xiaomi delivered 120 Hz
        // even when a lower rate was requested, so gravity filtering uses time.
        double alpha = 1 - Math.exp(-(now - previous) / 300.0);
        previous = now;
        gx += alpha * (x - gx); gy += alpha * (y - gy); gz += alpha * (z - gz);
        double ax = x - gx, ay = y - gy, az = z - gz;
        double magnitude = Math.sqrt(ax * ax + ay * ay + az * az);
        if (now - started < 400 || now < cooldown) return false;
        if (impulses > 0 && (now - peak > MAX_REVERSAL_MS
                || now - sequenceStarted > MAX_SEQUENCE_MS)) impulses = 0;
        if (magnitude < minimumAcceleration) return false;
        if (impulses == 0) {
            sequenceStarted = peak = now;
            px = ax / magnitude; py = ay / magnitude; pz = az / magnitude;
            impulses = 1;
        } else if (now - peak >= MIN_REVERSAL_MS
                && (ax * px + ay * py + az * pz) / magnitude < -.6) {
            // Count a new opposing stroke only, not every sample in a stroke.
            px = ax / magnitude; py = ay / magnitude; pz = az / magnitude;
            peak = now;
            if (++impulses == REQUIRED_IMPULSES) {
                impulses = 0;
                cooldown = now + 2000;
                return true;
            }
        }
        return false;
    }
}
