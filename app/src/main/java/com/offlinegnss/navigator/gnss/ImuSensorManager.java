package com.offlinegnss.navigator.gnss;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Advanced IMU Manager with Frame Rotation.
 * Converts Phone-Acceleration to Earth-Frame Acceleration using Quaternions.
 */
public class ImuSensorManager implements SensorEventListener {
    private final SensorManager sensorManager;
    private final Sensor linearAccel;
    private final Sensor rotationVector;

    private final float[] currentQuaternion = new float[4];
    private boolean hasRotation = false;
    private boolean isRunning = false;

    private Listener listener;

    public interface Listener {
        void onMotionUpdate(float[] earthFrameAccel, long timestampNanos);
    }

    public ImuSensorManager(Context context) {
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        linearAccel = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
        rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public synchronized void start() {
        if (isRunning) return;
        boolean anyStarted = false;
        if (linearAccel != null) {
            sensorManager.registerListener(this, linearAccel, SensorManager.SENSOR_DELAY_GAME);
            anyStarted = true;
        }
        if (rotationVector != null) {
            sensorManager.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME);
            anyStarted = true;
        }
        isRunning = anyStarted;
    }

    public synchronized void stop() {
        if (!isRunning) return;
        sensorManager.unregisterListener(this);
        isRunning = false;
        hasRotation = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!isRunning) return;
        
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getQuaternionFromVector(currentQuaternion, event.values);
            hasRotation = true;
        } else if (event.sensor.getType() == Sensor.TYPE_LINEAR_ACCELERATION && hasRotation) {
            float[] earthAccel = rotateVector(event.values, currentQuaternion);
            if (listener != null) listener.onMotionUpdate(earthAccel, event.timestamp);
        }
    }

    /**
     * Rotates a vector from Phone Frame to Earth Frame using a Quaternion.
     */
    private float[] rotateVector(float[] v, float[] q) {
        float x = v[0], y = v[1], z = v[2];
        float qw = q[0], qx = q[1], qy = q[2], qz = q[3];

        // Quaternion rotation: v' = q * v * q^-1
        float ix = qw * x + qy * z - qz * y;
        float iy = qw * y + qz * x - qx * z;
        float iz = qw * z + qx * y - qy * x;
        float iw = -qx * x - qy * y - qz * z;

        float rx = ix * qw + iw * -qx + iy * -qz - iz * -qy;
        float ry = iy * qw + iw * -qy + iz * -qx - ix * -qz;
        float rz = iz * qw + iw * -qz + ix * -qy - iy * -qx;

        return new float[]{rx, ry, rz};
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
