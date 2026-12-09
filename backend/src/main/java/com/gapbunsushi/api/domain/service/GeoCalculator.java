package com.gapbunsushi.api.domain.service;

import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class GeoCalculator {

    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final double METERS_PER_DEGREE_LAT = 111_320.0;
    private static final double TOKYO_WALKING_METERS_PER_MIN = 68.0;

    public record BoundingBox(double minLat, double maxLat, double minLng, double maxLng) {
    }

    public int distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return Math.max(1, (int) Math.round(EARTH_RADIUS_METERS * c));
    }

    public int walkingMinutes(int distanceMeters) {
        return Math.max(1, (int) Math.ceil(distanceMeters / TOKYO_WALKING_METERS_PER_MIN));
    }

    public BoundingBox boundingBox(double centerLat, double centerLng, int radiusMeters) {
        double latDelta = radiusMeters / METERS_PER_DEGREE_LAT;
        double cosLat = Math.max(0.01, Math.cos(Math.toRadians(centerLat)));
        double lngDelta = radiusMeters / (METERS_PER_DEGREE_LAT * cosLat);
        return new BoundingBox(
                centerLat - latDelta,
                centerLat + latDelta,
                centerLng - lngDelta,
                centerLng + lngDelta
        );
    }

    public String gridKey(double lat, double lng, String moodId) {
        long latE3 = Math.round(lat * 1000.0);
        long lngE3 = Math.round(lng * 1000.0);
        return String.format(Locale.ROOT, "%d:%d:%s", latE3, lngE3, moodId);
    }
}
