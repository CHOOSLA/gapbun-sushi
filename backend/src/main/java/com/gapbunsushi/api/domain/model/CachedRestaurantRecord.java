package com.gapbunsushi.api.domain.model;

import java.util.List;

public record CachedRestaurantRecord(
        String placeId,
        String nameKo,
        String nameLocal,
        String category,
        double lat,
        double lng,
        double rating,
        int userRatingCount,
        String priceLabel,
        String shortAddress,
        List<String> photoRefs,
        List<OpeningPeriod> openingPeriods,
        Boolean lastKnownOpenNow
) {
}
