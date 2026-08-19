package com.offlinegnss.navigator.gnss;

import static com.offlinegnss.navigator.gnss.Wgs84.*;

/**
 * Handles conversions between Geodetic (Lat, Lon, Alt) and ECEF (X, Y, Z) coordinates.
 */
public class CoordinateConverter {

    /**
     * Converts WGS84 Geodetic coordinates to ECEF X, Y, Z.
     * @param lat Latitude in degrees
     * @param lon Longitude in degrees
     * @param alt Altitude (ellipsoidal height) in meters
     * @return double array [X, Y, Z] in meters
     */
    public static double[] geodeticToEcef(double lat, double lon, double alt) {
        double phi = Math.toRadians(lat);
        double lambda = Math.toRadians(lon);
        
        double sinPhi = Math.sin(phi);
        double cosPhi = Math.cos(phi);
        double sinLambda = Math.sin(lambda);
        double cosLambda = Math.cos(lambda);
        
        double n = A / Math.sqrt(1.0 - E2 * sinPhi * sinPhi);
        
        double x = (n + alt) * cosPhi * cosLambda;
        double y = (n + alt) * cosPhi * sinLambda;
        double z = (n * (1.0 - E2) + alt) * sinPhi;
        
        return new double[]{x, y, z};
    }

    /**
     * Converts ECEF X, Y, Z to WGS84 Geodetic coordinates.
     * Uses the iterative Bowring's method for high precision.
     */
    public static double[] ecefToGeodetic(double x, double y, double z) {
        double p = Math.sqrt(x * x + y * y);
        double theta = Math.atan2(z * A, p * B);
        
        double sinTheta = Math.sin(theta);
        double cosTheta = Math.cos(theta);
        
        double lat = Math.atan2(z + EP2 * B * sinTheta * sinTheta * sinTheta,
                                p - E2 * A * cosTheta * cosTheta * cosTheta);
        
        double lon = Math.atan2(y, x);
        
        double sinLat = Math.sin(lat);
        double n = A / Math.sqrt(1.0 - E2 * sinLat * sinLat);
        
        double alt = (p / Math.cos(lat)) - n;
        
        return new double[]{Math.toDegrees(lat), Math.toDegrees(lon), alt};
    }
}
