package app.wizardryremote;

import android.hardware.ConsumerIrManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.Map;

final class LgIr {
    private static final int CARRIER_HZ = 38_000;
    private static final int FRAME_PERIOD_MS = 110;
    private static final int MAX_PENDING_TAPS = 5;
    private static final int ADDRESS = 0x04;
    private static final int[] REPEAT_FRAME = {9000, 2250, 560};

    // LG NEC commands in Flipper format (bits transmitted least significant first).
    private static final Map<String, Integer> CODES = Map.ofEntries(
            Map.entry("power", 0x08), Map.entry("stb", 0x3f),
            Map.entry("0", 0x10), Map.entry("1", 0x11), Map.entry("2", 0x12),
            Map.entry("3", 0x13), Map.entry("4", 0x14), Map.entry("5", 0x15),
            Map.entry("6", 0x16), Map.entry("7", 0x17), Map.entry("8", 0x18),
            Map.entry("9", 0x19), Map.entry("dash", 0x4c), Map.entry("list", 0x53),
            Map.entry("more", 0x96), Map.entry("ad", 0x91),
            Map.entry("volume-up", 0x02), Map.entry("volume-down", 0x03),
            Map.entry("mute", 0x09), Map.entry("channel-up", 0x00),
            Map.entry("channel-down", 0x01), Map.entry("home", 0x7c),
            Map.entry("settings", 0x43), Map.entry("up", 0x40), Map.entry("down", 0x41),
            Map.entry("left", 0x07), Map.entry("right", 0x06), Map.entry("ok", 0x44),
            Map.entry("back", 0x28), Map.entry("guide", 0xab),
            Map.entry("input", 0x0b), Map.entry("netflix", 0x56), Map.entry("prime", 0x5c),
            Map.entry("movies", 0x49), // Rakuten TV Movies shortcut used in supported regions.
            Map.entry("red", 0x72), Map.entry("green", 0x71), Map.entry("yellow", 0x63),
            Map.entry("blue", 0x61), Map.entry("play", 0xb0), Map.entry("pause", 0xba),
            Map.entry("stop", 0xb1), Map.entry("rewind", 0x8f), Map.entry("fast-forward", 0x8e),
            Map.entry("exit", 0x5b), Map.entry("info", 0xaa), Map.entry("captions", 0x39),
            Map.entry("sleep", 0x0e), Map.entry("tv", 0x0f), Map.entry("disney", 0x31),
            Map.entry("hdmi-1", 0xce), Map.entry("hdmi-2", 0xcc), Map.entry("hdmi-3", 0xe9), Map.entry("hdmi-4", 0xda),
            Map.entry("power-on", 0xc4), Map.entry("power-off", 0xc5)
    );

    private final ConsumerIrManager emitter;
    private final HandlerThread thread = new HandlerThread("Infrared");
    private final Handler worker;
    private final ArrayDeque<Integer> taps = new ArrayDeque<>();
    private final Runnable sendFrame = this::sendFrame;
    private final Runnable onFailure;
    private volatile boolean enabled;
    private Integer held;
    private boolean firstHoldFrame;
    private long holdUntil;
    private long nextFrame;
    private boolean sequenceActive;

    LgIr(ConsumerIrManager emitter, Runnable onFailure) {
        this.emitter = emitter;
        this.onFailure = onFailure;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    String status() {
        try {
            if (emitter == null || !emitter.hasIrEmitter()) return "No IR blaster found";
            ConsumerIrManager.CarrierFrequencyRange[] ranges = emitter.getCarrierFrequencies();
            if (ranges == null || ranges.length == 0) return "IR ready";
            for (ConsumerIrManager.CarrierFrequencyRange range : ranges) {
                if (range.getMinFrequency() <= CARRIER_HZ && CARRIER_HZ <= range.getMaxFrequency()) {
                    return "IR ready";
                }
            }
            return "38 kHz IR unavailable";
        } catch (RuntimeException error) {
            Log.w("WizardryIR", "Could not query the IR blaster", error);
            return "IR service unavailable";
        }
    }

    boolean hasEmitter() {
        try { return emitter != null && emitter.hasIrEmitter(); }
        catch (RuntimeException error) { return false; }
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) worker.post(() -> {
            sequenceActive = false;
            held = null;
            taps.clear();
            worker.removeCallbacks(sendFrame);
        });
    }

    void command(String key, boolean hold) {
        Integer code = key == null ? null : CODES.get(key);
        if (!enabled || code == null) return;
        worker.post(() -> {
            if (!enabled) return;
            if (sequenceActive) { taps.clear(); sequenceActive = false; }
            if (hold) {
                held = code;
                holdUntil = SystemClock.uptimeMillis() + 8000;
                firstHoldFrame = true;
            } else {
                held = null;
                enqueue(code);
            }
            schedule();
        });
    }

    void release() {
        worker.post(() -> {
            if (held != null && firstHoldFrame && enabled) enqueue(held);
            held = null;
            schedule();
        });
    }

    boolean supports(String[] keys) {
        if (keys == null || keys.length == 0 || keys.length > 6) return false;
        for (String key : keys) if (!CODES.containsKey(key)) return false;
        return true;
    }

    void sequence(String[] keys) {
        if (!enabled || !supports(keys)) return;
        worker.post(() -> {
            if (!enabled) return;
            held = null;
            taps.clear();
            sequenceActive = true;
            // At most TV + four digits + OK, kept together at the normal IR cadence.
            for (String key : keys) taps.addLast(CODES.get(key));
            schedule();
        });
    }

    private void enqueue(int code) {
        if (taps.size() < MAX_PENDING_TAPS) taps.addLast(code);
    }

    void close() {
        setEnabled(false);
        thread.quitSafely();
    }

    private void schedule() {
        worker.removeCallbacks(sendFrame);
        if (enabled && (!taps.isEmpty() || held != null)) {
            worker.postAtTime(sendFrame, nextFrame);
        }
    }

    private void sendFrame() {
        if (!enabled) return;
        if (SystemClock.uptimeMillis() >= holdUntil) held = null;
        Integer tap = taps.pollFirst();
        if (taps.isEmpty()) sequenceActive = false;
        if (tap == null && held == null) return;
        int[] pattern = tap != null ? encode(tap) : firstHoldFrame ? encode(held) : REPEAT_FRAME;
        if (tap == null) firstHoldFrame = false;
        nextFrame = SystemClock.uptimeMillis() + FRAME_PERIOD_MS;
        try {
            if (emitter == null || !emitter.hasIrEmitter()) {
                onFailure.run();
                taps.clear();
                held = null;
                return;
            }
            emitter.transmit(CARRIER_HZ, pattern);
        } catch (RuntimeException error) {
            Log.w("WizardryIR", "IR transmission failed", error);
            taps.clear();
            held = null;
            onFailure.run();
        }
        schedule();
    }

    static int[] encode(int command) {
        int[] pattern = new int[67];
        pattern[0] = 9000;
        pattern[1] = 4500;
        int[] bytes = {ADDRESS, ADDRESS ^ 0xff, command, command ^ 0xff};
        int index = 2;
        for (int value : bytes) {
            for (int bit = 0; bit < 8; bit++) {
                pattern[index++] = 560;
                pattern[index++] = (value & (1 << bit)) == 0 ? 560 : 1690;
            }
        }
        pattern[index] = 560;
        return pattern;
    }
}
