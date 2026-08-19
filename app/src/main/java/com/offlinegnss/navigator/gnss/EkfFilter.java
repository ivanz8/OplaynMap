package com.offlinegnss.navigator.gnss;

/**
 * Extended Kalman Filter (EKF) with Stabilized Physics.
 */
public class EkfFilter {
    private static final int STATE_SIZE = 8;
    
    private final Matrix x; 
    private Matrix p; 
    private final Matrix q; 
    
    private long lastTimestampNanos = -1;

    public EkfFilter() {
        x = new Matrix(STATE_SIZE, 1);
        p = Matrix.identity(STATE_SIZE);
        for (int i = 0; i < 3; i++) p.set(i, i, 50.0); 
        for (int i = 3; i < 6; i++) p.set(i, i, 5.0);  
        p.set(6, 6, 1000.0); 
        p.set(7, 7, 10.0); 
        
        q = Matrix.identity(STATE_SIZE);
        setProcessNoise(0.1, 0.1, 10.0); 
    }

    public void setState(double[] ecef, double[] vel, double clockBias, double clockDrift) {
        x.set(0, 0, ecef[0]); x.set(1, 0, ecef[1]); x.set(2, 0, ecef[2]);
        x.set(3, 0, vel[0]);  x.set(4, 0, vel[1]);  x.set(5, 0, vel[2]);
        x.set(6, 0, clockBias); x.set(7, 0, clockDrift);
    }

    public void setProcessNoise(double posNoise, double velNoise, double clockNoise) {
        for (int i = 0; i < 3; i++) q.set(i, i, posNoise);
        for (int i = 3; i < 6; i++) q.set(i, i, velNoise);
        q.set(6, 6, clockNoise);
        q.set(7, 7, clockNoise * 0.1);
    }

    public void predict(long timestampNanos, float[] earthFrameAccel) {
        if (lastTimestampNanos < 0) { lastTimestampNanos = timestampNanos; return; }
        double dt = (timestampNanos - lastTimestampNanos) / 1e9;
        lastTimestampNanos = timestampNanos;
        
        // RELAXED GATE: Allow up to 2 seconds between updates for GPS/IMU fusion
        if (dt <= 0 || dt > 2.0) return; 

        double damp = 0.95;
        for (int i = 0; i < 3; i++) {
            double a = (earthFrameAccel != null) ? earthFrameAccel[i] : 0;
            if (Math.abs(a) < 0.05) a = 0; 
            
            x.set(i, 0, x.get(i, 0) + x.get(i+3, 0) * dt + 0.5 * a * dt * dt);
            x.set(i+3, 0, (x.get(i+3, 0) + a * dt) * damp); 
        }
        x.set(6, 0, x.get(6, 0) + x.get(7, 0) * dt);

        Matrix f = Matrix.identity(STATE_SIZE);
        f.set(0, 3, dt); f.set(1, 4, dt); f.set(2, 5, dt);
        f.set(6, 7, dt);

        p = f.multiply(p).multiply(f.transpose());
        for (int i = 0; i < STATE_SIZE; i++) p.set(i, i, p.get(i, i) + q.get(i, i) * dt);
    }

    public void updatePosition(double[] observedEcef, float accuracy) {
        Matrix h = new Matrix(3, STATE_SIZE);
        h.set(0, 0, 1); h.set(1, 1, 1); h.set(2, 2, 1); 

        Matrix z = new Matrix(3, 1);
        z.set(0, 0, observedEcef[0]); z.set(1, 0, observedEcef[1]); z.set(2, 0, observedEcef[2]);

        Matrix residual = new Matrix(3, 1);
        for (int i = 0; i < 3; i++) residual.set(i, 0, z.get(i, 0) - x.get(i, 0));

        Matrix r = Matrix.identity(3);
        double var = Math.max(accuracy * accuracy, 1.0); 
        for (int i = 0; i < 3; i++) r.set(i, i, var);

        Matrix ht = h.transpose();
        Matrix s = h.multiply(p).multiply(ht);
        for (int i = 0; i < 3; i++) s.set(i, i, s.get(i, i) + r.get(i, i));

        Matrix sInv = s.invert();
        if (sInv == null) return;

        Matrix k = p.multiply(ht).multiply(sInv);
        Matrix update = k.multiply(residual);
        
        for (int i = 0; i < STATE_SIZE; i++) x.set(i, 0, x.get(i, 0) + update.get(i, 0));

        Matrix kh = k.multiply(h);
        Matrix i_kh = Matrix.identity(STATE_SIZE);
        for (int row = 0; row < STATE_SIZE; row++) {
            for (int col = 0; col < STATE_SIZE; col++) {
                i_kh.set(row, col, i_kh.get(row, col) - kh.get(row, col));
            }
        }
        p = i_kh.multiply(p);
    }

    public double[] getPosition() {
        return new double[]{x.get(0, 0), x.get(1, 0), x.get(2, 0)};
    }

    public double getHorizontalUncertainty() {
        return Math.sqrt(Math.abs(p.get(0, 0)) + Math.abs(p.get(1, 1)));
    }
}
