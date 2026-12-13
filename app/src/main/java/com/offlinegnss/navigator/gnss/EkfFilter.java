package com.offlinegnss.navigator.gnss;

/**
 * Constant-velocity Kalman filter in the local east/north plane (metres).
 * Fuses GPS position with GPS speed and bearing. The model is linear; the class name is historical.
 * Each axis is filtered separately. The position is stored as latitude/longitude and the
 * local plane is re-centred on it at every step, so there is no long-range projection error.
 */
public class EkfFilter {
    private static final double METERS_PER_DEGREE = 111_320.0;
    private static final double ACCEL_SIGMA = 1.5;      // m/s^2, expected manoeuvring
    private static final double MAX_GAP_SECONDS = 10.0; // longer gaps restart the filter
    private static final double GATE = 25.0;            // 5-sigma outlier gate
    private static final int MAX_REJECTS = 3;           // then believe the new position

    private static final class Axis {
        double v;                // velocity, m/s
        double pp, pv, vv;       // covariance of (position, velocity)

        void reset(double posVar) {
            v = 0; pp = posVar; pv = 0; vv = 100.0;
        }

        /** Advances the covariance and returns the position change in metres. */
        double predict(double dt) {
            double q = ACCEL_SIGMA * ACCEL_SIGMA;
            pp += dt * (2 * pv + dt * vv) + q * dt * dt * dt * dt / 4;
            pv += dt * vv + q * dt * dt * dt / 2;
            vv += q * dt * dt;
            return v * dt;
        }

        /** Position measurement given as an offset from the predicted position. */
        double updatePosition(double offset, double var) {
            double s = pp + var;
            double kp = pp / s, kv = pv / s;
            v += kv * offset;
            vv -= kv * pv;
            pv -= kp * pv;
            pp -= kp * pp;
            return kp * offset;
        }

        /** Velocity measurement; returns the resulting position correction. */
        double updateVelocity(double measured, double var) {
            double s = vv + var;
            double kp = pv / s, kv = vv / s;
            double residual = measured - v;
            v += kv * residual;
            pp -= kp * pv;
            pv -= kv * pv;
            vv -= kv * vv;
            return kp * residual;
        }
    }

    private final Axis east = new Axis();
    private final Axis north = new Axis();
    private double lat, lon;
    private long lastTimeNanos;
    private boolean initialized = false;
    private int rejects = 0;

    /**
     * Feeds one GPS fix.
     *
     * @param accuracy      horizontal accuracy radius in metres
     * @param speed         ground speed in m/s, or NaN if unknown
     * @param bearing       course over ground in degrees from north, or NaN if unknown
     * @param speedAccuracy speed accuracy in m/s, or NaN if unknown
     */
    public void update(long timeNanos, double latDeg, double lonDeg, float accuracy,
                       float speed, float bearing, float speedAccuracy) {
        // Android reports a 68% radius; one axis is about two thirds of it.
        double sigma = Math.max(accuracy / 1.5, 1.0);
        double posVar = sigma * sigma;

        double dt = initialized ? (timeNanos - lastTimeNanos) / 1e9 : 0;
        if (!initialized || dt > MAX_GAP_SECONDS) {
            reset(timeNanos, latDeg, lonDeg, posVar);
        } else {
            if (dt <= 0) return; // stale or duplicate fix
            lastTimeNanos = timeNanos;
            move(east.predict(dt), north.predict(dt));

            double dLon = latLonWrap(lonDeg - lon);
            double e = dLon * metersPerDegreeLon();
            double n = (latDeg - lat) * METERS_PER_DEGREE;
            double distance = e * e / (east.pp + posVar) + n * n / (north.pp + posVar);
            if (distance > GATE) {
                if (++rejects < MAX_REJECTS) return; // ignore a single jump
                reset(timeNanos, latDeg, lonDeg, posVar);
            } else {
                rejects = 0;
                move(east.updatePosition(e, posVar), north.updatePosition(n, posVar));
            }
        }
        applyVelocity(speed, bearing, speedAccuracy);
    }

    private void reset(long timeNanos, double latDeg, double lonDeg, double posVar) {
        lat = latDeg;
        lon = lonDeg;
        east.reset(posVar);
        north.reset(posVar);
        lastTimeNanos = timeNanos;
        initialized = true;
        rejects = 0;
    }

    private void applyVelocity(float speed, float bearing, float speedAccuracy) {
        if (Float.isNaN(speed)) return;
        double sigma = Float.isNaN(speedAccuracy) ? 0.5 : Math.max(speedAccuracy, 0.2);
        double ve, vn;
        if (speed < 0.5f) {
            ve = 0; // standing still: bearing is meaningless, damp the drift
            vn = 0;
        } else if (!Float.isNaN(bearing)) {
            double b = Math.toRadians(bearing);
            ve = speed * Math.sin(b);
            vn = speed * Math.cos(b);
        } else {
            return;
        }
        double var = sigma * sigma;
        move(east.updateVelocity(ve, var), north.updateVelocity(vn, var));
    }

    private void move(double eastMeters, double northMeters) {
        lon = latLonWrap(lon + eastMeters / metersPerDegreeLon());
        lat += northMeters / METERS_PER_DEGREE;
    }

    private double metersPerDegreeLon() {
        return METERS_PER_DEGREE * Math.max(Math.cos(Math.toRadians(lat)), 0.01);
    }

    private static double latLonWrap(double degrees) {
        if (degrees > 180) return degrees - 360;
        if (degrees < -180) return degrees + 360;
        return degrees;
    }

    public double getLatitude() { return lat; }

    public double getLongitude() { return lon; }

    public float getSpeed() { return (float) Math.hypot(east.v, north.v); }

    public float getBearing() {
        return (float) ((Math.toDegrees(Math.atan2(east.v, north.v)) + 360) % 360);
    }

    /** Horizontal accuracy radius in metres, on the same scale as Android's getAccuracy(). */
    public double getHorizontalUncertainty() {
        return 1.5 * Math.sqrt((east.pp + north.pp) / 2);
    }
}
