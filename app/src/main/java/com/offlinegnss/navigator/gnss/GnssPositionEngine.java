package com.offlinegnss.navigator.gnss;

import android.content.Context;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.List;

/**
 * Master positioning engine: the single source of the position shown on the map.
 * Filters system GPS fixes and collects raw GNSS measurements for diagnostics.
 */
public class GnssPositionEngine {
    private static final String TAG = "GnssEngine";

    private final GnssMeasurementCollector collector;
    private final GnssNavigationMessageCollector navCollector;
    private final GnssQualityAnalyzer analyzer;
    private final EkfFilter ekf;
    private final SourceSelector selector = new SourceSelector();
    
    private final HandlerThread engineThread;
    private final Handler engineHandler;

    private Listener listener;
    private boolean isRunning = false;
    
    private int currentSatsVisible = 0;
    private int currentSatsUsed = 0;
    private int currentL5Count = 0;
    private long lastDiagnosticsMillis = 0;
    private double altitude = 0;

    public interface Listener {
        void onPositionEstimated(PositionEstimate estimate);
        void onDiagnosticsUpdated(List<SatelliteObservation> observations);
        /** Satellites with a signal (tracked) and satellites used in the phone's own fix. Called on the engine thread. */
        default void onSatelliteStatus(int tracked, int usedInFix) {}
    }

    public GnssPositionEngine(Context context) {
        this.collector = new GnssMeasurementCollector(context);
        this.navCollector = new GnssNavigationMessageCollector(context);
        this.analyzer = new GnssQualityAnalyzer();
        this.ekf = new EkfFilter();

        this.engineThread = new HandlerThread("GnssEngineThread");
        this.engineThread.start();
        this.engineHandler = new Handler(engineThread.getLooper());

        this.collector.setListener(new GnssMeasurementCollector.Listener() {
            @Override
            public void onRawMeasurementsReceived(GnssMeasurementsEvent event) {
                engineHandler.post(() -> processMeasurements(event));
            }
            @Override public void onStatusChanged(GnssStatus status) {
                Listener l = listener;
                if (l == null) return;
                // A satellite counts as heard once it has a signal; satellites only listed from the almanac do not.
                int tracked = 0, used = 0;
                for (int i = 0; i < status.getSatelliteCount(); i++) {
                    if (status.getCn0DbHz(i) > 0f) tracked++;
                    if (status.usedInFix(i)) used++;
                }
                l.onSatelliteStatus(tracked, used);
            }
        });
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public synchronized void start() {
        if (isRunning) return;
        isRunning = true;
        collector.startTracking(engineHandler);
        navCollector.start(engineHandler);
        Log.i(TAG, "GNSS Position Engine started.");
    }

    public synchronized void stop() {
        if (!isRunning) return;
        isRunning = false;
        collector.stopTracking();
        navCollector.stop();
        // Remove pending tasks
        engineHandler.removeCallbacksAndMessages(null);
        Log.i(TAG, "GNSS Position Engine stopped.");
    }

    public void destroy() {
        stop();
        if (engineThread.isAlive()) {
            engineThread.quitSafely();
        }
    }

    private void processMeasurements(GnssMeasurementsEvent event) {
        if (!isRunning) return;

        List<SatelliteObservation> observations = analyzer.processEpoch(event);
        int used = 0, l5 = 0;
        for (SatelliteObservation obs : observations) {
            // Note: isUsedInSolution currently just means "passed QC"
            if (obs.isUsedInSolution) used++;
            if (obs.isL5()) l5++;
        }
        currentSatsUsed = used;
        currentSatsVisible = observations.size();
        currentL5Count = l5;

        if (listener != null) {
            long now = System.currentTimeMillis();
            if (now - lastDiagnosticsMillis > 500) {
                lastDiagnosticsMillis = now;
                listener.onDiagnosticsUpdated(observations);
            }
        }

        // A raw GNSS solver is not used: ephemeris calculation is not fully implemented.
    }

    public void onSystemLocationReceived(Location location) {
        if (!isRunning) return;

        engineHandler.post(() -> {
            boolean network = LocationManager.NETWORK_PROVIDER.equals(location.getProvider());
            boolean fused = "fused".equals(location.getProvider());
            float accuracy = location.hasAccuracy() ? location.getAccuracy() : 20f;
            // A very rough fused fix (usually cell towers only) would put the arrow somewhere random.
            if (fused && accuracy > 100f) return;
            float speed = location.hasSpeed() ? location.getSpeed() : Float.NaN;
            if (!selector.accept(network, accuracy, speed, location.getElapsedRealtimeNanos())) return;

            float speedAccuracy = location.hasSpeedAccuracy()
                ? location.getSpeedAccuracyMetersPerSecond() : Float.NaN;
            ekf.update(location.getElapsedRealtimeNanos(),
                location.getLatitude(), location.getLongitude(),
                accuracy, speed,
                location.hasBearing() ? location.getBearing() : Float.NaN,
                speedAccuracy);
            if (location.hasAltitude()) altitude = location.getAltitude();
            dispatchEstimate(fused ? "FUSED" : network ? "WIFI/CELL" : "GPS-FILTERED");
        });
    }

    private void dispatchEstimate(String solType) {
        if (listener == null) return;

        double lat = ekf.getLatitude();
        double lon = ekf.getLongitude();
        double[] ecef = CoordinateConverter.geodeticToEcef(lat, lon, altitude);
        float hSigma = (float) ekf.getHorizontalUncertainty();

        PositionEstimate estimate = new PositionEstimate(
            lat, lon, altitude, ecef[0], ecef[1], ecef[2],
            hSigma, hSigma * 1.5f, 1.0f, 1.0f, 1.0f,
            currentSatsUsed, currentSatsVisible, currentL5Count,
            solType, System.nanoTime(),
            ekf.getSpeed(), ekf.getBearing()
        );
        listener.onPositionEstimated(estimate);
    }
}
