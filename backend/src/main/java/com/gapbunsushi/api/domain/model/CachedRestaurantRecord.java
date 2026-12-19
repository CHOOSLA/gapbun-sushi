package com.gapbunsushi.api.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * datedPeriods 가 null 이면 Google 이 날짜별 영업시간을 제공하지 않은 식당이다.
 * hoursValidUntil 은 영업 정보를 믿을 수 있는 기한이며 시드 식당은 null 이다.
 */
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
        Boolean lastKnownOpenNow,
        List<DatedOpeningPeriod> datedPeriods,
        Instant hoursValidUntil
) {
    public boolean hasValidHoursAt(Instant now) {
        return hoursValidUntil != null && now.isBefore(hoursValidUntil);
    }
}
