package com.offlinegnss.navigator.gnss;

/**
 * Light clean-up of the system GPS fixes (pure Java). The class name is historical: there is no
 * Kalman filter any more, because the phone's GPS chip already filters its own output.
 *
 * Moving:   the GPS fix is shown as it is, so there is no lag in turns.
 * Standing: fixes are averaged, weighted by accuracy, to stop the arrow from wandering.
 * Bad fix:  a sudden jump or a much worse fix is ignored, at most twice in a row.
 * The accuracy reported is the chip's own, never a smaller figure made up by averaging.
 */
public class EkfFilter {
    private static final double METERS_PER_DEGREE = 111_320.0;
    private static final double MAX_GAP_SECONDS = 10.0; // longer gaps start over
    private static final float MOVING_SPEED = 0.7f;     // m/s, below this we count as standing
    private static final double MIN_RELEASE = 8.0;      // m, moving further than this ends averaging
    private static final double JUMP_SLACK = 15.0;      // m
    private static final float POOR_ACCURACY = 30f;     // m
    private static final int MAX_REJECTS = 2;           // then believe the new position

    private double lat, lon;
    private float shownAccuracy;
    private float lastAccuracy;
    private float lastSpeed;
    private float bearingDeg;
    private double weightSum; // > 0 while averaging a standing position
    private long lastTimeNanos;
    private boolean initialized = false;
    private int rejects = 0;

    /**
     * Feeds one GPS fix.
     *
     * @param accuracy      horizontal accuracy radius in metres
     * @param speed         ground speed in m/s, or NaN if unknown
     * @param bearing       course over ground in degrees from north, or NaN if unknown
     * @param speedAccuracy speed accuracy in m/s, or NaN if unknown (not used)
     */
    public void update(long timeNanos, double latDeg, double lonDeg, float accuracy,
                       float speed, float bearing, float speedAccuracy) {
        float acc = Math.max(accuracy, 1f);
        float v = Float.isNaN(speed) ? 0f : speed;
        boolean moving = v >= MOVING_SPEED;

        double dt = initialized ? (timeNanos - lastTimeNanos) / 1e9 : 0;
        if (initialized && dt <= 0) return; // stale or duplicate fix

        boolean fresh = !initialized || dt > MAX_GAP_SECONDS;
        double distance = fresh ? 0 : distanceMeters(lat, lon, latDeg, lonDeg);
        if (!fresh) {
            double reachable = acc + lastAccuracy + Math.max(v, lastSpeed) * dt * 2 + JUMP_SLACK;
            boolean jump = distance > reachable;
            boolean poor = acc > POOR_ACCURACY && acc > 3 * lastAccuracy;
            if ((jump || poor) && rejects < MAX_REJECTS) {
                rejects++;
                return;
            }
        }
        rejects = 0;

        boolean stillThere = !fresh && !moving && distance <= Math.max(2 * acc, MIN_RELEASE);
        double weight = 1.0 / (acc * acc);
        if (stillThere && weightSum > 0) {
            // The cap keeps each new fix worth at least a tenth, so the average can still drift.
            weightSum = Math.min(weightSum + weight, 10 * weight);
            double share = weight / weightSum;
            lat += (latDeg - lat) * share;
            lon = wrap(lon + wrap(lonDeg - lon) * share);
            shownAccuracy = acc;
        } else {
            lat = latDeg;
            lon = lonDeg;
            shownAccuracy = acc;
            weightSum = moving ? 0 : weight;
        }

        if (moving && !Float.isNaN(bearing)) bearingDeg = bearing;
        lastSpeed = moving ? v : 0f;
        lastAccuracy = acc;
        lastTimeNanos = timeNanos;
        initialized = true;
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double north = (lat2 - lat1) * METERS_PER_DEGREE;
        double east = wrap(lon2 - lon1) * METERS_PER_DEGREE * Math.cos(Math.toRadians(lat1));
        return Math.hypot(east, north);
    }

    private static double wrap(double degrees) {
        if (degrees > 180) return degrees - 360;
        if (degrees < -180) return degrees + 360;
        return degrees;
    }

    public double getLatitude() { return lat; }

    public double getLongitude() { return lon; }

    public float getSpeed() { return lastSpeed; }

    /** Last direction of travel; kept while standing. */
    public float getBearing() { return bearingDeg; }

    /** Horizontal accuracy radius in metres, on the same scale as Android's getAccuracy(). */
    public double getHorizontalUncertainty() {
        return shownAccuracy;
    }
}
