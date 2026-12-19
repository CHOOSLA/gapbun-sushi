package com.gapbunsushi.api.domain.service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GeoCalculator {

    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final double METERS_PER_DEGREE_LAT = 111_320.0;
    private static final double WALKING_METERS_PER_MIN = 68.0;

    public record BoundingBox(double minLat, double maxLat, double minLng, double maxLng) {
        public double centerLat() {
            return (minLat + maxLat) / 2;
        }

        public double centerLng() {
            return (minLng + maxLng) / 2;
        }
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
        return Math.max(1, (int) Math.ceil(distanceMeters / WALKING_METERS_PER_MIN));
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
        return gridKey(Math.round(lat * 1000.0), Math.round(lng * 1000.0), moodId);
    }

    /** 이 위도 또는 경도가 속한 격자의 중심. */
    public double gridCenter(double degrees) {
        return Math.round(degrees * 1000.0) / 1000.0;
    }

    /** 이 위치가 속한 격자와, 중심이 지정 거리 안에 있는 이웃 격자의 키. */
    public Set<String> gridKeysWithin(double lat, double lng, String moodId, int distanceMeters) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(gridKey(lat, lng, moodId));
        BoundingBox box = boundingBox(lat, lng, distanceMeters);
        for (long latE3 = Math.round(box.minLat() * 1000.0); latE3 <= Math.round(box.maxLat() * 1000.0); latE3++) {
            for (long lngE3 = Math.round(box.minLng() * 1000.0); lngE3 <= Math.round(box.maxLng() * 1000.0); lngE3++) {
                if (distanceMeters(lat, lng, latE3 / 1000.0, lngE3 / 1000.0) <= distanceMeters) {
                    keys.add(gridKey(latE3, lngE3, moodId));
                }
            }
        }
        return keys;
    }

    private static String gridKey(long latE3, long lngE3, String moodId) {
        return String.format(Locale.ROOT, "%d:%d:%s", latE3, lngE3, moodId);
    }
}
