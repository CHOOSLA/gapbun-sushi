package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GeoCalculatorTest {

    private final GeoCalculator geo = new GeoCalculator();

    @Test
    void calculatesShinjukuWalkingDistanceAndMinutesAccurately() {
        // Shinjuku Station (35.6896, 139.7006) -> Fuunji Ramen (35.6871, 139.6968)
        int meters = geo.distanceMeters(35.6896, 139.7006, 35.6871, 139.6968);
        assertThat(meters).isBetween(400, 460);
        assertThat(geo.walkingMinutes(meters)).isEqualTo(7);
    }

    @Test
    void boundingBoxContainsPointsWithinRadiusAndExcludesFarPoints() {
        var box = geo.boundingBox(35.6896, 139.7006, 800);
        assertThat(35.6871).isBetween(box.minLat(), box.maxLat());
        assertThat(139.6968).isBetween(box.minLng(), box.maxLng());
        // Shibuya (35.6580) is ~3.5km south -> outside 800m box
        assertThat(35.6580).isLessThan(box.minLat());
    }
}
