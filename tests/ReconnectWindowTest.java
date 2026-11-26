package app.wizardryremote;

public final class ReconnectWindowTest {
    private static void equal(long actual, long expected) {
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }
    public static void main(String[] args) {
        ReconnectWindow window = new ReconnectWindow();
        equal(window.nextDelay(0), -1);
        window.start(1_000);
        equal(window.nextDelay(1_000), 2_500);
        equal(window.nextDelay(120_999), 2_500);
        equal(window.nextDelay(121_000), 15_000);
        equal(window.remaining(301_000), 0);
        equal(window.nextDelay(301_000), -1);
        // Exercise the entire wake-up sequence with slow, failed connection attempts.
        long now=1_000; int fast=0, slow=0;
        while (true) {
            now+=6_500;
            long delay=window.nextDelay(now);
            if(delay<0)break;
            if(delay==2_500)fast++;else slow++;
            now+=delay;
            if(now>=301_000)throw new AssertionError("Attempt after deadline");
        }
        if(fast<10||slow<5)throw new AssertionError("Both retry phases must be exercised");
        window.stop();
        equal(window.nextDelay(150_000),-1);
        window.start(900_000); // A later connection loss gets a fresh five-minute window.
        equal(window.nextDelay(900_000),2_500);
        equal(window.remaining(900_000),300_000);
        System.out.println("PASS: fast and slow retries, full outage, cancellation and fresh deadline.");
    }
}
