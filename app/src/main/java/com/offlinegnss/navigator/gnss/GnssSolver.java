package com.offlinegnss.navigator.gnss;

import java.util.ArrayList;
import java.util.List;

/**
 * Weighted Least Squares (WLS) solver for GNSS position fixes.
 * [EXPERIMENTAL] - This component is currently incomplete and disabled by default.
 * Produces independent position estimates and precision metrics (DOP).
 */
public class GnssSolver {
    private static final int STATE_SIZE = 4; // X, Y, Z, dt
    private static final double LIGHT_SPEED = 299792458.0;

    public PositionEstimate solveWls(List<SatelliteObservation> observations, double[] initialGuess) {
        if (observations.size() < 4) return null;

        double[] state = initialGuess.clone();
        Matrix designMatrix = null;
        Matrix weightMatrix = null;
        
        int iterations = 0;
        boolean converged = false;

        while (iterations < 10 && !converged) {
            designMatrix = new Matrix(observations.size(), STATE_SIZE);
            weightMatrix = new Matrix(observations.size(), observations.size());
            Matrix residualVector = new Matrix(observations.size(), 1);

            for (int i = 0; i < observations.size(); i++) {
                SatelliteObservation obs = observations.get(i);
                
                // SAT POSITION LOGIC:
                // In Phase 2, we use Unit Vectors if full XYZ is unavailable.
                // If the app has an ephemeris source, we calculate [Sx, Sy, Sz] here.
                double[] satPos = getSatellitePosition(obs); 
                if (satPos == null) continue;

                double dx = state[0] - satPos[0];
                double dy = state[1] - satPos[1];
                double dz = state[2] - satPos[2];
                double rho = Math.sqrt(dx * dx + dy * dy + dz * dz);

                // H matrix (Geometry)
                designMatrix.set(i, 0, dx / rho);
                designMatrix.set(i, 1, dy / rho);
                designMatrix.set(i, 2, dz / rho);
                designMatrix.set(i, 3, 1.0); 

                weightMatrix.set(i, i, obs.weight);

                // Residual calculation: Observed - Predicted
                // Use Hatch-smoothed pseudorange for highest accuracy
                double r = obs.smoothedPseudorange - (rho + state[3]);
                residualVector.set(i, 0, r);
            }

            // Normal Equations: dx = (H'WH)^-1 * H'Wr
            Matrix ht = designMatrix.transpose();
            Matrix htw = ht.multiply(weightMatrix);
            Matrix htwh = htw.multiply(designMatrix);
            Matrix inv = htwh.invert();
            if (inv == null) return null; 

            Matrix update = inv.multiply(htw).multiply(residualVector);
            
            for (int i = 0; i < STATE_SIZE; i++) state[i] += update.get(i, 0);

            // Convergence check (0.1m threshold)
            if (Math.sqrt(update.get(0,0)*update.get(0,0) + 
                          update.get(1,0)*update.get(1,0) + 
                          update.get(2,0)*update.get(2,0)) < 0.1) {
                converged = true;
            }
            iterations++;
        }

        if (converged && designMatrix != null) {
            return buildEstimate(state, designMatrix, observations);
        }

        return null;
    }

    private PositionEstimate buildEstimate(double[] state, Matrix h, List<SatelliteObservation> obs) {
        double[] geo = CoordinateConverter.ecefToGeodetic(state[0], state[1], state[2]);
        
        // Calculate precision (DOP) from geometry matrix H
        // DOP = sqrt(diag(H'H)^-1)
        Matrix ht = h.transpose();
        Matrix hthInv = ht.multiply(h).invert();
        
        float pdop = 99, hdop = 99, vdop = 99;
        if (hthInv != null) {
            pdop = (float) Math.sqrt(hthInv.get(0,0) + hthInv.get(1,1) + hthInv.get(2,2));
            hdop = (float) Math.sqrt(hthInv.get(0,0) + hthInv.get(1,1));
            vdop = (float) Math.sqrt(hthInv.get(2,2));
        }

        return new PositionEstimate(
            geo[0], geo[1], geo[2],
            state[0], state[1], state[2],
            hdop * 3.0f, vdop * 5.0f, // Error estimate scale
            hdop, vdop, pdop,
            obs.size(), obs.size(), 0, // l5Count placeholder
            "WLS-HATCH", System.nanoTime()
        );
    }

    private double[] getSatellitePosition(SatelliteObservation obs) {
        // Ephemeris decoders to be implemented.
        // For Phase 2 evaluation, return a sample position if needed.
        return null; 
    }
}
