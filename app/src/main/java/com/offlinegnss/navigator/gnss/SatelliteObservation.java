package com.offlinegnss.navigator.gnss;

/**
 * Data model for a single satellite observation.
 * Optimized for Dual-Frequency (L1/L5) and Carrier-Phase tracking.
 */
public class SatelliteObservation {
    public final int svid;
    public final int constellationType;
    public final float carrierFrequencyHz;
    public final double cn0DbHz;
    public final double pseudorangeRateMps;
    public final double pseudorangeRateUncertaintyMps;
    public final long state;
    
    // Raw Timing & Phase
    public double receivedSvTimeNanos;
    public double pseudorangeMeters;
    public double adrMeters; 
    public int adrState;

    // Hatch Filter & Smoothing
    public double smoothedPseudorange = -1;
    public int hatchCounter = 0;
    
    // Weighting & QC
    public double weight = 1.0;
    public boolean isUsedInSolution = false;
    public String rejectionReason = "";

    public SatelliteObservation(int svid, int constellationType, float carrierFrequencyHz, 
                                double cn0DbHz, double pseudorangeRateMps, 
                                double pseudorangeRateUncertaintyMps, long state) {
        this.svid = svid;
        this.constellationType = constellationType;
        this.carrierFrequencyHz = carrierFrequencyHz;
        this.cn0DbHz = cn0DbHz;
        this.pseudorangeRateMps = pseudorangeRateMps;
        this.pseudorangeRateUncertaintyMps = pseudorangeRateUncertaintyMps;
        this.state = state;
    }

    /**
     * Identifies if this signal is on the L5/E5a frequency (approx 1.176 GHz).
     */
    public boolean isL5() {
        return carrierFrequencyHz > 1.1f * 1e9 && carrierFrequencyHz < 1.2f * 1e9;
    }

    public String getConstellationName() {
        switch (constellationType) {
            case 1: return "GPS";
            case 3: return "GLONASS";
            case 5: return "BEIDOU";
            case 6: return "GALILEO";
            default: return "OTHER";
        }
    }

    public String getSignalKey() {
        return constellationType + "_" + svid + "_" + (isL5() ? "L5" : "L1");
    }
}
