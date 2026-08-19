package com.offlinegnss.navigator.gnss;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssNavigationMessage;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.HashMap;
import java.util.Map;

/**
 * Collects and parses raw navigation bits (ephemeris) from satellites.
 * Ensures idempotent start/stop.
 */
public class GnssNavigationMessageCollector {
    private static final String TAG = "NavCollector";
    
    private final LocationManager locationManager;
    private final Context context;
    private final Map<Integer, GpsEphemeris> ephemerisStore = new HashMap<>();
    private boolean isRunning = false;

    public GnssNavigationMessageCollector(Context context) {
        this.context = context;
        this.locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    public synchronized void start(Handler handler) {
        if (isRunning) return;
        
        if (locationManager == null) return;
        
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) 
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                locationManager.registerGnssNavigationMessageCallback(navCallback, handler);
                isRunning = true;
                Log.d(TAG, "Navigation message callback registered.");
            } catch (SecurityException e) {
                Log.e(TAG, "SecurityException while registering Nav message callback", e);
            }
        }
    }

    public synchronized void stop() {
        if (!isRunning) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                locationManager.unregisterGnssNavigationMessageCallback(navCallback);
            } catch (Exception e) {
                Log.w(TAG, "Error unregistering Nav message callback", e);
            }
        }
        isRunning = false;
    }

    public double[] getSatellitePosition(int svid, double gpsTime) {
        GpsEphemeris eph = ephemerisStore.get(svid);
        if (eph != null) {
            return eph.calculatePosition(gpsTime);
        }
        return null;
    }

    private final GnssNavigationMessage.Callback navCallback = 
        new GnssNavigationMessage.Callback() {
            @Override
            public void onGnssNavigationMessageReceived(GnssNavigationMessage event) {
                if (!isRunning) return;
                if (event.getType() == GnssNavigationMessage.TYPE_GPS_L1CA) {
                    processGpsMessage(event);
                }
            }
        };

    private void processGpsMessage(GnssNavigationMessage event) {
        // Placeholder for future subframe bit manipulation logic.
    }
}
