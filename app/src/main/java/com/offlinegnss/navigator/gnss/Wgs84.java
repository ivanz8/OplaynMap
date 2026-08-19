package com.offlinegnss.navigator.gnss;

/**
 * Constants and basic properties for the WGS84 ellipsoid.
 */
public class Wgs84 {
    // Semi-major axis (meters)
    public static final double A = 6378137.0;
    
    // Flattening
    public static final double F = 1.0 / 298.257223563;
    
    // Semi-minor axis (meters)
    public static final double B = A * (1.0 - F);
    
    // First eccentricity squared
    public static final double E2 = (A * A - B * B) / (A * A);
    
    // Second eccentricity squared
    public static final double EP2 = (A * A - B * B) / (B * B);

    private Wgs84() {} // Utility class
}
