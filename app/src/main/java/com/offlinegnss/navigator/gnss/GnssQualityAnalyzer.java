package com.offlinegnss.navigator.gnss;

import android.location.GnssClock;
import android.location.GnssMeasurement;
import android.location.GnssMeasurementsEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Performs QC, Hatch smoothing, and Dual-Frequency Ionosphere Cancellation.
 */
public class GnssQualityAnalyzer {
    
    private static final double LIGHT_SPEED = 299792458.0;
    private static final double FREQ_L1 = 1575.42e6;
    private static final double FREQ_L5 = 1176.45e6;
    private static final int HATCH_WINDOW = 100;

    private final Map<String, SatelliteObservation> filterState = new HashMap<>();
    
    public List<SatelliteObservation> processEpoch(GnssMeasurementsEvent event) {
        Map<Integer, List<SatelliteObservation>> satGroups = new HashMap<>();
        GnssClock clock = event.getClock();
        
        // 1. Collect and Calculate Raw Pseudoranges
        for (GnssMeasurement m : event.getMeasurements()) {
            SatelliteObservation obs = new SatelliteObservation(
                m.getSvid(), m.getConstellationType(), m.getCarrierFrequencyHz(),
                m.getCn0DbHz(), m.getPseudorangeRateMetersPerSecond(),
                m.getPseudorangeRateUncertaintyMetersPerSecond(), m.getState()
            );

            obs.receivedSvTimeNanos = m.getReceivedSvTimeNanos();
            obs.pseudorangeMeters = calculateRawPseudorange(clock, m);
            obs.adrMeters = m.getAccumulatedDeltaRangeMeters();
            obs.adrState = m.getAccumulatedDeltaRangeState();

            if (isValid(obs)) {
                if (!satGroups.containsKey(obs.svid)) satGroups.put(obs.svid, new ArrayList<>());
                satGroups.get(obs.svid).add(obs);
            }
        }
        
        // 2. Perform Dual-Frequency Ionosphere Cancellation
        List<SatelliteObservation> finalObservations = new ArrayList<>();
        for (List<SatelliteObservation> signals : satGroups.values()) {
            SatelliteObservation bestSignal = signals.get(0);
            
            if (signals.size() > 1) {
                // We have multiple frequencies for this SV!
                SatelliteObservation l1 = null, l5 = null;
                for (SatelliteObservation s : signals) {
                    if (s.isL5()) l5 = s; else l1 = s;
                }
                
                if (l1 != null && l5 != null) {
                    // IONOSPHERE-FREE COMBINATION
                    double gamma = (FREQ_L1 * FREQ_L1) / (FREQ_L5 * FREQ_L5);
                    bestSignal.pseudorangeMeters = (gamma * l1.pseudorangeMeters - l5.pseudorangeMeters) / (gamma - 1.0);
                    bestSignal.weight *= 2.0; // Higher confidence in IF combination
                    bestSignal.rejectionReason = "DUAL-FREQ";
                }
            }
            
            applyHatchFilter(bestSignal);
            bestSignal.weight = calculateWeight(bestSignal);
            bestSignal.isUsedInSolution = true;
            finalObservations.add(bestSignal);
        }
        
        return finalObservations;
    }

    private double calculateRawPseudorange(GnssClock clock, GnssMeasurement m) {
        long timeNanos = clock.getTimeNanos();
        double fullBiasNanos = clock.getFullBiasNanos();
        double rxTimeNanos = timeNanos - (fullBiasNanos + clock.getBiasNanos());
        double travelTimeNanos = rxTimeNanos - m.getReceivedSvTimeNanos();
        while (travelTimeNanos < 0) travelTimeNanos += 604800e9;
        return (travelTimeNanos / 1e9) * LIGHT_SPEED;
    }

    private void applyHatchFilter(SatelliteObservation obs) {
        String key = obs.getSignalKey();
        SatelliteObservation prev = filterState.get(key);
        boolean adrValid = (obs.adrState & 0x1) != 0;
        boolean cycleSlip = (obs.adrState & 0x4) != 0;
        
        if (prev == null || !adrValid || cycleSlip) {
            obs.smoothedPseudorange = obs.pseudorangeMeters;
            obs.hatchCounter = 1;
        } else {
            double deltaAdr = obs.adrMeters - prev.adrMeters;
            int k = Math.min(prev.hatchCounter + 1, HATCH_WINDOW);
            obs.smoothedPseudorange = (1.0 / k) * obs.pseudorangeMeters + (1.0 - 1.0 / k) * (prev.smoothedPseudorange + deltaAdr);
            obs.hatchCounter = k;
        }
        filterState.put(key, obs);
    }

    private boolean isValid(SatelliteObservation obs) {
        if (obs.cn0DbHz < 18.0) return false;
        if ((obs.state & 0x8) == 0 && (obs.state & 0x80) == 0) return false;
        return obs.pseudorangeMeters > 0 && obs.pseudorangeMeters < 50e6;
    }

    private double calculateWeight(SatelliteObservation obs) {
        double snrWeight = Math.pow(10, (obs.cn0DbHz - 25) / 10.0);
        return snrWeight * (0.5 + 0.5 * (obs.hatchCounter / (double) HATCH_WINDOW));
    }
}
