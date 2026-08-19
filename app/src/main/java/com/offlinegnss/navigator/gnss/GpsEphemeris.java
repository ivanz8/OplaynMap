package com.offlinegnss.navigator.gnss;

/**
 * Data model for GPS Ephemeris parameters (Subframes 1, 2, 3).
 * [EXPERIMENTAL] - Satellite position calculation is implemented but parsing logic is incomplete.
 * Used to calculate precise satellite positions in ECEF.
 */
public class GpsEphemeris {
    public int svid;
    public int week;
    public double toe; // Time of Ephemeris
    public double toc; // Time of Clock
    
    // Orbital Parameters (Keplerian)
    public double sqrtA; // Square root of semi-major axis
    public double e;     // Eccentricity
    public double i0;    // Inclination at reference time
    public double omeg0; // Longitude of ascending node
    public double omega; // Argument of perigee
    public double m0;    // Mean anomaly at reference time
    
    // Rates and Perturbations
    public double deltaN; // Mean motion difference
    public double idot;   // Rate of inclination angle
    public double omegadot; // Rate of right ascension
    
    // Correction Coefficients (Harmonics)
    public double cuc, cus;
    public double crc, crs;
    public double cic, cis;
    
    // Clock Corrections
    public double af0, af1, af2; // Polynomial clock coefficients
    public double tgd;           // Group delay

    /**
     * Calculates the Satellite ECEF position at a specific GPS time.
     * Follows the standard IS-GPS-200 calculation.
     */
    public double[] calculatePosition(double gpsTime) {
        double mu = 3.986005e14;      // WGS84 Earth gravitational constant
        double omegaE = 7.2921151467e-5; // WGS84 Earth rotation rate
        
        double dt = gpsTime - toe;
        if (dt > 302400) dt -= 604800;
        else if (dt < -302400) dt += 604800;
        
        double a = sqrtA * sqrtA;
        double n0 = Math.sqrt(mu / (a * a * a));
        double n = n0 + deltaN;
        
        double mk = m0 + n * dt;
        
        // Iterative solution for Eccentric Anomaly (E)
        double ek = mk;
        for (int i = 0; i < 10; i++) {
            ek = mk + e * Math.sin(ek);
        }
        
        double vk = Math.atan2(Math.sqrt(1 - e * e) * Math.sin(ek), Math.cos(ek) - e);
        double phik = vk + omega;
        
        // Harmonics corrections
        double duk = cuc * Math.cos(2 * phik) + cus * Math.sin(2 * phik);
        double drk = crc * Math.cos(2 * phik) + crs * Math.sin(2 * phik);
        double dik = cic * Math.cos(2 * phik) + cis * Math.sin(2 * phik);
        
        double uk = phik + duk;
        double rk = a * (1 - e * Math.cos(ek)) + drk;
        double ik = i0 + dik + idot * dt;
        
        double xk_prime = rk * Math.cos(uk);
        double yk_prime = rk * Math.sin(uk);
        
        double omegak = omeg0 + (omegadot - omegaE) * dt - omegaE * toe;
        
        double x = xk_prime * Math.cos(omegak) - yk_prime * Math.cos(ik) * Math.sin(omegak);
        double y = xk_prime * Math.sin(omegak) + yk_prime * Math.cos(ik) * Math.cos(omegak);
        double z = yk_prime * Math.sin(ik);
        
        return new double[]{x, y, z};
    }
}
