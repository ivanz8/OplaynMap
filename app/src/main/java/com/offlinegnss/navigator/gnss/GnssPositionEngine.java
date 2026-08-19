package com.offlinegnss.navigator.gnss;

import android.content.Context;
import android.location.GnssMeasurementsEvent;
import android.location.GnssStatus;
import android.location.Location;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.List;

/**
 * Master positioning engine with Throttled UI and Stabilized Fusion.
 * Handles lifecycle and thread safety for GNSS and IMU sensors.
 */
public class GnssPositionEngine {
    private static final String TAG = "GnssEngine";

    private final GnssMeasurementCollector collector;
    private final GnssNavigationMessageCollector navCollector;
    private final GnssQualityAnalyzer analyzer;
    private final ImuSensorManager imuManager;
    private final GnssSolver solver;
    private final EkfFilter ekf;
    
    private final HandlerThread engineThread;
    private final Handler engineHandler;

    private Listener listener;
    private boolean isSeeded = false;
    private boolean isRunning = false;
    
    private int currentSatsVisible = 0;
    private int currentSatsUsed = 0;
    private int currentL5Count = 0;
    
    // UI Throttling
    private long lastUiUpdateMillis = 0;
    private static final long UI_UPDATE_INTERVAL_MS = 50; // 20Hz UI refresh

    public interface Listener {
        void onPositionEstimated(PositionEstimate estimate);
        void onDiagnosticsUpdated(List<SatelliteObservation> observations);
    }

    public GnssPositionEngine(Context context) {
        this.collector = new GnssMeasurementCollector(context);
        this.navCollector = new GnssNavigationMessageCollector(context);
        this.analyzer = new GnssQualityAnalyzer();
        this.imuManager = new ImuSensorManager(context);
        this.solver = new GnssSolver();
        this.ekf = new EkfFilter();

        this.engineThread = new HandlerThread("GnssEngineThread");
        this.engineThread.start();
        this.engineHandler = new Handler(engineThread.getLooper());

        this.collector.setListener(new GnssMeasurementCollector.Listener() {
            @Override
            public void onRawMeasurementsReceived(GnssMeasurementsEvent event) {
                engineHandler.post(() -> processMeasurements(event));
            }
            @Override public void onStatusChanged(GnssStatus status) {}
        });

        this.imuManager.setListener((earthAccel, timestamp) -> {
            engineHandler.post(() -> {
                if (isRunning && isSeeded) {
                    ekf.predict(timestamp, earthAccel);
                    dispatchEstimateThrottled("INS-PREDICT");
                }
            });
        });
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public synchronized void start() {
        if (isRunning) return;
        isRunning = true;
        collector.startTracking(engineHandler);
        navCollector.start(engineHandler);
        imuManager.start();
        Log.i(TAG, "GNSS Position Engine started.");
    }

    public synchronized void stop() {
        if (!isRunning) return;
        isRunning = false;
        collector.stopTracking();
        navCollector.stop();
        imuManager.stop();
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
            if (System.currentTimeMillis() - lastUiUpdateMillis > 500) {
                listener.onDiagnosticsUpdated(observations);
            }
        }

        // Phase 3: EXPERIMENTAL - Raw solver path is currently disabled/incomplete
        // as ephemeris calculation is not fully implemented.
        /*
        if (isSeeded) {
            PositionEstimate rawFix = solver.solveWls(observations, ekf.getPosition());
            if (rawFix != null) {
                // ... update EKF ...
            }
        }
        */
    }

    public void onSystemLocationReceived(Location location) {
        if (!isRunning) return;
        
        engineHandler.post(() -> {
            double[] ecef = CoordinateConverter.geodeticToEcef(location.getLatitude(), location.getLongitude(), location.getAltitude());
            if (!isSeeded) {
                ekf.setState(ecef, new double[]{0,0,0}, 0, 0);
                isSeeded = true;
            } else {
                // We use system GPS to correct the EKF state.
                // Truthful label: System-derived filtered position.
                ekf.updatePosition(ecef, location.getAccuracy());
            }
            dispatchEstimateThrottled("SYSTEM-FUSED");
        });
    }

    private void dispatchEstimateThrottled(String solType) {
        if (listener == null) return;
        
        long now = System.currentTimeMillis();
        if (now - lastUiUpdateMillis < UI_UPDATE_INTERVAL_MS) return;
        lastUiUpdateMillis = now;

        double[] pos = ekf.getPosition();
        double[] geo = CoordinateConverter.ecefToGeodetic(pos[0], pos[1], pos[2]);
        float hSigma = (float) ekf.getHorizontalUncertainty();
        
        PositionEstimate estimate = new PositionEstimate(
            geo[0], geo[1], geo[2], pos[0], pos[1], pos[2],
            hSigma, hSigma * 1.5f, 1.0f, 1.0f, 1.0f,
            currentSatsUsed, currentSatsVisible, currentL5Count,
            solType, System.nanoTime()
        );
        listener.onPositionEstimated(estimate);
    }

    public void setInitialFix(double lat, double lon, double alt) {
        if (isSeeded) return;
        engineHandler.post(() -> {
            ekf.setState(CoordinateConverter.geodeticToEcef(lat, lon, alt), new double[]{0,0,0}, 0, 0);
            isSeeded = true;
        });
    }
}
