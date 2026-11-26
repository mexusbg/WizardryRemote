package app.wizardryremote;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Offline gesture replay; never accesses an Android device or TV. */
public final class ShakeGestureTest {
    private record Sample(long ms, double x, double y, double z) { }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static ShakeGesture settled() {
        return settled("balanced");
    }

    private static ShakeGesture settled(String strength) {
        ShakeGesture gesture = new ShakeGesture();
        gesture.strength(strength);
        for (long t = 1000; t <= 1500; t += 10)
            check(!gesture.sample(0, 0, 9.81, t), "Stationary phone triggered");
        return gesture;
    }

    private static int strokes(ShakeGesture gesture, long start, int count, int interval) {
        return strokes(gesture, start, count, interval, 24);
    }

    private static int strokes(ShakeGesture gesture, long start, int count, int interval, double acceleration) {
        int triggers = 0;
        for (int i = 0; i < count; i++) {
            long t = start + (long) i * interval;
            if (gesture.sample(i % 2 == 0 ? acceleration : -acceleration, 0, 9.81, t)) triggers++;
        }
        return triggers;
    }

    private static List<Sample> load(String filename) throws Exception {
        List<Sample> samples = new ArrayList<>();
        List<String> lines = Files.readAllLines(Path.of("tests/fixtures/shake", filename));
        for (String line : lines.subList(1, lines.size())) {
            String[] values = line.split(",");
            samples.add(new Sample(Long.parseLong(values[0]), Double.parseDouble(values[1]),
                    Double.parseDouble(values[2]), Double.parseDouble(values[3])));
        }
        return samples;
    }

    private static int replay(List<Sample> samples, int interval, int phase, boolean rotate, String strength) {
        ShakeGesture gesture = new ShakeGesture();
        gesture.strength(strength);
        long next = phase;
        int triggers = 0;
        for (Sample s : samples) {
            if (s.ms < next) continue;
            next = s.ms + interval;
            boolean triggered = rotate ? gesture.sample(s.z, s.x, s.y, 1000 + s.ms)
                    : gesture.sample(s.x, s.y, s.z, 1000 + s.ms);
            if (triggered) triggers++;
        }
        return triggers;
    }

    public static void main(String[] args) throws Exception {
        check(strokes(settled("gentle"), 1600, 4, 100, 10) == 1, "Gentle effort did not recognize a softer shake");
        check(strokes(settled("firm"), 1600, 4, 100, 10) == 0, "Firm effort accepted a soft shake");
        check(strokes(settled("gentle"), 1600, 2, 100) == 0, "Gentle effort accepted two jolts");
        check(strokes(settled(), 1600, 1, 100) == 0, "Pickup jolt triggered");
        check(strokes(settled(), 1600, 2, 100) == 0, "Two opposing jolts triggered");
        check(strokes(settled(), 1600, 3, 100) == 0, "Incomplete shake triggered");
        ShakeGesture gesture = settled();
        check(strokes(gesture, 1600, 4, 100) == 1, "Deliberate oscillation not detected");
        check(strokes(gesture, 2000, 12, 100) == 0, "Shake cooldown ignored");
        check(strokes(settled(), 1600, 4, 20) == 0, "Rapid vibration triggered");
        check(strokes(settled(), 1600, 4, 400) == 0, "Separated handling jolts triggered");
        gesture = settled();
        check(strokes(gesture, 1600, 2, 100) == 0, "First half shake triggered");
        check(strokes(gesture, 2500, 2, 100) == 0, "Resumed sequence after sensor gap");
        gesture = settled();
        check(!gesture.sample(Double.NaN, 0, 9.81, 1600), "Invalid sensor value triggered");
        check(!gesture.sample(20, 0, 9.81, 1500), "Duplicate timestamp triggered");
        check(!gesture.sample(-20, 0, 9.81, 1400), "Out-of-order timestamp triggered");
        gesture.reset();
        check(strokes(gesture, 3000, 4, 100) == 0, "Startup transient triggered");
        gesture = settled();
        for (long t = 1600; t < 6000; t += 10) {
            double angle = (t - 1600) / 1000.0;
            check(!gesture.sample(9.81 * Math.sin(angle), 0, 9.81 * Math.cos(angle), t),
                    "Orientation change triggered");
        }

        if (!Files.isRegularFile(Path.of("tests/fixtures/shake/deliberate.csv"))
                || !Files.isRegularFile(Path.of("tests/fixtures/shake/normal.csv"))) {
            System.out.println("PASS: synthetic gesture behavior. Local sensor recordings were not provided.");
            return;
        }
        List<Sample> deliberate = load("deliberate.csv");
        List<Sample> normal = load("normal.csv");
        int replays = 0;
        for (String strength : new String[]{"gentle", "balanced", "firm"}) {
        for (boolean rotate : new boolean[]{false, true}) {
            for (int interval : new int[]{0, 16, 33, 45, 50}) {
                for (int phase : new int[]{0, 10, 20, 30, 40}) {
                    check(replay(deliberate, interval, phase, rotate, strength) > 0,
                            "Recorded shake missed: interval=" + interval + " phase=" + phase);
                    check(replay(normal, interval, phase, rotate, strength) == 0,
                            "Recorded ordinary handling triggered");
                    replays += 2;
                }
            }
        }
        }
        System.out.println("PASS: gesture behavior and " + replays + " recorded-trace replays; no TV/device access.");
    }
}
