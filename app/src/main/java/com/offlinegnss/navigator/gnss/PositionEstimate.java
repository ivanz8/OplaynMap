package com.offlinegnss.navigator.gnss;

import android.location.Location;
import java.util.Locale;

/**
 * Advanced Data Model for GNSS+IMU Position Estimates.
 */
public class PositionEstimate {
    public final double lat, lon, alt;
    public final double x, y, z;
    public final float hSigma, vSigma;
    public final float hdop, vdop, pdop;
    public final int satsUsed, satsVisible, l5Count;
    public final String solutionType;
    public final long timestampNanos;
    public final float speed, bearing;

    public PositionEstimate(double lat, double lon, double alt, 
                            double x, double y, double z,
                            float hSigma, float vSigma,
                            float hdop, float vdop, float pdop,
                            int satsUsed, int satsVisible, int l5Count,
                            String solutionType, long timestampNanos,
                            float speed, float bearing) {
        this.speed = speed;
        this.bearing = bearing;
        this.lat = lat; this.lon = lon; this.alt = alt;
        this.x = x; this.y = y; this.z = z;
        this.hSigma = hSigma; this.vSigma = vSigma;
        this.hdop = hdop; this.vdop = vdop; this.pdop = pdop;
        this.satsUsed = satsUsed; this.satsVisible = satsVisible;
        this.l5Count = l5Count;
        this.solutionType = solutionType;
        this.timestampNanos = timestampNanos;
    }

    public Location toAndroidLocation() {
        Location loc = new Location("GNSS_ENGINE");
        loc.setLatitude(lat); loc.setLongitude(lon); loc.setAltitude(alt);
        loc.setAccuracy(hSigma);
        loc.setSpeed(speed);
        if (speed >= 0.5f) loc.setBearing(bearing);
        if (android.os.Build.VERSION.SDK_INT >= 26) loc.setVerticalAccuracyMeters(vSigma);
        loc.setTime(System.currentTimeMillis());
        return loc;
    }
}
