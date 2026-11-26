package app.wizardryremote;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

final class GyroPointer implements SensorEventListener {
    private static final double DEAD_ZONE = 0.026;
    private final SensorManager manager;
    private final Sensor gyro;
    private final Sensor gravity;
    private final LgPointer pointer;
    private final Runnable moved;
    private boolean active;
    private long previous;
    private long lastSend;
    private double gx;
    private double gy;
    private double gz;
    private double yaw;
    private double pitch;
    private double dx;
    private double dy;
    private double sensitivity = 1;

    GyroPointer(SensorManager manager, LgPointer pointer, Runnable moved) {
        this.manager = manager;
        this.pointer = pointer;
        this.moved = moved;
        gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        Sensor gravitySensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY);
        gravity = gravitySensor != null ? gravitySensor : manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    boolean available() {
        return gyro != null && gravity != null;
    }

    void sensitivity(int percent) {
        sensitivity = Math.max(40, Math.min(250, percent)) / 100.0;
    }

    boolean start() {
        stop();
        if (!available()) return false;
        active = manager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
                && manager.registerListener(this, gravity, SensorManager.SENSOR_DELAY_GAME);
        if (!active) stop();
        return active;
    }

    void stop() {
        manager.unregisterListener(this);
        active = false;
        previous = lastSend = 0;
        gx = gy = gz = yaw = pitch = dx = dy = 0;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!active) return;
        if (event.sensor.getType() != Sensor.TYPE_GYROSCOPE) {
            double weight = gx == 0 && gy == 0 && gz == 0 ? 1 : .15;
            gx += weight * (event.values[0] - gx);
            gy += weight * (event.values[1] - gy);
            gz += weight * (event.values[2] - gz);
            return;
        }
        long lastReading = previous;
        previous = event.timestamp;
        double elapsed = (event.timestamp - lastReading) * 1e-9;
        double norm = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (lastReading == 0 || elapsed <= 0 || elapsed > .12 || norm < 4) return;

        // Yaw follows the vertical axis whether the phone lies flat or stands upright.
        double verticalRate = (gx * event.values[0] + gy * event.values[1] + gz * event.values[2]) / norm;
        double alpha = elapsed / (.018 + elapsed);
        yaw += alpha * (verticalRate - yaw);
        pitch += alpha * (event.values[0] - pitch);
        double gain = sensitivity * 860 * elapsed;
        dx -= deadZone(yaw) * gain;
        dy -= deadZone(pitch) * gain;
        if (event.timestamp - lastSend < 16_000_000) return;

        int pixelsX = (int) dx;
        int pixelsY = (int) dy;
        dx -= pixelsX;
        dy -= pixelsY;
        lastSend = event.timestamp;
        pointer.move(pixelsX, pixelsY);
        if (pixelsX != 0 || pixelsY != 0) moved.run();
    }

    private static double deadZone(double rate) {
        return Math.copySign(Math.max(0, Math.abs(rate) - DEAD_ZONE), rate);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
