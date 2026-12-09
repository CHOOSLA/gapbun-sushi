package com.gapbunsushi.api.domain.model;

import java.util.Set;

public enum WalkingRadiusStep {
    WALK5("walk5", 400),
    WALK10("walk10", 800),
    WALK15("walk15", 1200);

    private static final Set<Integer> ALLOWED_METERS = Set.of(400, 800, 1200);

    private final String key;
    private final int meters;

    WalkingRadiusStep(String key, int meters) {
        this.key = key;
        this.meters = meters;
    }

    public String getKey() {
        return key;
    }

    public int getMeters() {
        return meters;
    }

    public static int validateMeters(Integer rawMeters) {
        if (rawMeters == null) {
            return WALK10.meters;
        }
        if (!ALLOWED_METERS.contains(rawMeters)) {
            throw new IllegalArgumentException("Radius must be one of 400, 800, or 1200 meters");
        }
        return rawMeters;
    }
}
