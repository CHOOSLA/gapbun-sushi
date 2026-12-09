package com.gapbunsushi.api.web.dto;

import java.util.List;

public record CandidateItemDto(
        String id,
        String name,
        String localName,
        String category,
        String categoryLabel,
        LocationPoint location,
        int distanceMeters,
        int walkingMinutes,
        List<String> photos,
        double rating,
        int userRatingCount,
        String priceLabel,
        boolean isOpenNow,
        String closesAtIso,
        String closesAtLabel,
        boolean isClosingSoon,
        String googleMapsDirectionsUrl,
        String shortAddress
) {
    public record LocationPoint(double lat, double lng) {
    }
}
