package app.wizardryremote;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

final class ShakeToAim implements SensorEventListener {
    private final SensorManager manager;
    private final Sensor accelerometer;
    private final Runnable shaken;
    private final ShakeGesture gesture = new ShakeGesture();
    private boolean active;

    ShakeToAim(SensorManager manager, Runnable shaken) {
        this.manager = manager;
        this.shaken = shaken;
        accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, false);
    }

    boolean available() { return accelerometer != null; }
    boolean isActive() { return active; }
    void strength(String value) { gesture.strength(value); }

    void start() {
        if (active || !available()) return;
        gesture.reset();
        // Non-wake-up sensor, 20 Hz, foreground only. No wake lock.
        active = manager.registerListener(this, accelerometer, 50_000);
    }

    void stop() {
        manager.unregisterListener(this);
        active = false;
        gesture.reset();
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (active && gesture.sample(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000))
            shaken.run();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
