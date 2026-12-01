package com.vorticast.util;

public final class GeospatialUtils {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private GeospatialUtils() {}

    public static double haversineDistanceKm(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaPhi = Math.toRadians(lat2 - lat1);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double a = Math.pow(Math.sin(deltaPhi / 2.0), 2)
            + Math.cos(phi1) * Math.cos(phi2) * Math.pow(Math.sin(deltaLambda / 2.0), 2);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));

        return Math.round(EARTH_RADIUS_KM * c * 100.0) / 100.0;
    }

    public static Double calculateSpeedKmh(double distanceKm, double timeElapsedHours) {
        if (timeElapsedHours <= 0) {
            return null;
        }
        return Math.round((distanceKm / timeElapsedHours) * 100.0) / 100.0;
    }
}

