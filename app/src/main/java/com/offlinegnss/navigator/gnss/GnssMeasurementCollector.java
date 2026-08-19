package com.offlinegnss.navigator.gnss;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

/**
 * Modular collector for Android Raw GNSS Measurements.
 * Handles hardware callbacks and ensures idempotent start/stop.
 */
public class GnssMeasurementCollector {
    private static final String TAG = "GnssCollector";

    private final LocationManager locationManager;
    private final Context context;
    private boolean isTracking = false;

    private Listener listener;

    public interface Listener {
        void onRawMeasurementsReceived(GnssMeasurementsEvent event);
        void onStatusChanged(GnssStatus status);
    }

    public GnssMeasurementCollector(Context context) {
        this.context = context;
        this.locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * Starts collecting raw GNSS measurements if supported and permitted.
     */
    public synchronized boolean startTracking(Handler handler) {
        if (isTracking) return true;

        if (locationManager == null) {
            Log.e(TAG, "LocationManager is null");
            return false;
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) 
                != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Fine location permission not granted for raw GNSS");
            return false;
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                locationManager.registerGnssMeasurementsCallback(measurementsCallback, handler);
                locationManager.registerGnssStatusCallback(gnssStatusCallback, handler);
                isTracking = true;
                return true;
            }
        } catch (SecurityException e) {
            Log.e(TAG, "SecurityException while registering GNSS callbacks", e);
        }
        return false;
    }

    public synchronized void stopTracking() {
        if (!isTracking) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                locationManager.unregisterGnssMeasurementsCallback(measurementsCallback);
                locationManager.unregisterGnssStatusCallback(gnssStatusCallback);
            } catch (Exception e) {
                Log.w(TAG, "Error unregistering GNSS callbacks", e);
            }
        }
        isTracking = false;
    }

    private final GnssMeasurementsEvent.Callback measurementsCallback = 
        new GnssMeasurementsEvent.Callback() {
            @Override
            public void onGnssMeasurementsReceived(GnssMeasurementsEvent event) {
                if (listener != null && isTracking) {
                    listener.onRawMeasurementsReceived(event);
                }
            }
        };

    private final GnssStatus.Callback gnssStatusCallback = 
        new GnssStatus.Callback() {
            @Override
            public void onSatelliteStatusChanged(@NonNull GnssStatus status) {
                if (listener != null && isTracking) {
                    listener.onStatusChanged(status);
                }
            }
        };
}
