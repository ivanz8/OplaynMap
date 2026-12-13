package com.offlinegnss.navigator.gnss;

/**
 * Decides whether a new fix from GPS or from Wi-Fi/mobile network positioning should be used
 * (pure Java). GPS wins when it is good; the network position takes over when GPS is weak or
 * silent, which is the normal case indoors.
 */
public class SourceSelector {
    private static final double NETWORK_FRESH_SECONDS = 30.0; // network fixes arrive slowly
    private static final double GPS_FRESH_SECONDS = 10.0;
    private static final float GOOD_GPS_ACCURACY = 20f;       // m, always trusted
    private static final float USABLE_MOVING_ACCURACY = 30f;  // m
    private static final float MOVING_SPEED = 1.5f;           // m/s
    private static final float MARGIN = 1.3f;                 // how much better counts as better
    private static final float MAX_NETWORK_ACCURACY = 100f;   // m, rougher fixes are ignored

    private float gpsAccuracy, networkAccuracy;
    private long gpsNanos, networkNanos;
    private boolean hasGps, hasNetwork;

    /** @param speed ground speed in m/s, or NaN if unknown */
    public boolean accept(boolean network, float accuracy, float speed, long timeNanos) {
        if (network) {
            // A very rough fix (usually cell towers only) puts the arrow somewhere random.
            if (accuracy > MAX_NETWORK_ACCURACY) return false;
            boolean gpsSilent = !hasGps || seconds(gpsNanos, timeNanos) > GPS_FRESH_SECONDS;
            boolean better = hasGps && gpsAccuracy > GOOD_GPS_ACCURACY
                && accuracy * MARGIN < gpsAccuracy;
            hasNetwork = true;
            networkAccuracy = accuracy;
            networkNanos = timeNanos;
            return gpsSilent || better;
        }
        hasGps = true;
        gpsAccuracy = accuracy;
        gpsNanos = timeNanos;
        boolean moving = speed >= MOVING_SPEED && accuracy <= USABLE_MOVING_ACCURACY; // NaN is false
        boolean networkBetter = hasNetwork
            && seconds(networkNanos, timeNanos) <= NETWORK_FRESH_SECONDS
            && accuracy > GOOD_GPS_ACCURACY
            && accuracy > networkAccuracy * MARGIN;
        return moving || !networkBetter;
    }

    private static double seconds(long from, long to) {
        return (to - from) / 1e9;
    }
}
