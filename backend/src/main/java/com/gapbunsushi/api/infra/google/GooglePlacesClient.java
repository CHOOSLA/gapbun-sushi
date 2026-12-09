package com.gapbunsushi.api.infra.google;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import com.gapbunsushi.api.domain.service.GeoCalculator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GooglePlacesClient {

    private static final String PLACES_FIELD_MASK = String.join(",",
            "places.id",
            "places.displayName",
            "places.primaryType",
            "places.types",
            "places.location",
            "places.rating",
            "places.userRatingCount",
            "places.priceLevel",
            "places.currentOpeningHours",
            "places.regularOpeningHours",
            "places.photos",
            "places.shortFormattedAddress",
            "places.formattedAddress"
    );

    private final RestClient restClient;
    private final String apiKey;

    public GooglePlacesClient(
            RestClient googlePlacesRestClient,
            @Value("${app.places.api-key:}") String apiKey
    ) {
        this.restClient = googlePlacesRestClient;
        this.apiKey = apiKey;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public record NormalizedUpstreamPlace(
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
            Boolean openNowSnapshot
    ) {
    }

    public List<NormalizedUpstreamPlace> fetchPlaces(
            double centerLat,
            double centerLng,
            int radiusMeters,
            FoodMood mood,
            GeoCalculator.BoundingBox boundingBox
    ) {
        if (!isConfigured()) {
            return List.of();
        }
        try {
            PlacesSearchResponse raw = (mood == FoodMood.ALL)
                    ? callSearchNearby(centerLat, centerLng, radiusMeters, mood)
                    : callSearchText(mood, boundingBox);
            if (raw == null || raw.places() == null) {
                return List.of();
            }
            List<NormalizedUpstreamPlace> result = new ArrayList<>();
            for (RawPlace place : raw.places()) {
                NormalizedUpstreamPlace mapped = mapPlace(place, mood);
                if (mapped != null) {
                    result.add(mapped);
                }
            }
            return result;
        } catch (RestClientException ex) {
            throw new UpstreamPlacesException("주변 식당 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.", ex);
        }
    }

    public String resolvePhotoUri(String photoRef, int maxWidthPx) {
        if (!isConfigured()) {
            throw new UpstreamPlacesException("Google Places API key is not configured", null);
        }
        try {
            PhotoMediaResponse res = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/{photoRef}/media")
                            .queryParam("maxWidthPx", maxWidthPx)
                            .queryParam("skipHttpRedirect", true)
                            .queryParam("key", apiKey)
                            .build(photoRef))
                    .retrieve()
                    .body(PhotoMediaResponse.class);
            if (res == null || res.photoUri() == null || res.photoUri().isBlank()) {
                throw new UpstreamPlacesException("사진 URL을 해석하지 못했습니다.", null);
            }
            return res.photoUri();
        } catch (RestClientException ex) {
            throw new UpstreamPlacesException("식당 사진을 불러오지 못했습니다.", ex);
        }
    }

    private PlacesSearchResponse callSearchNearby(double lat, double lng, int radiusMeters, FoodMood mood) {
        Map<String, Object> body = Map.of(
                "includedTypes", mood.getIncludedTypes(),
                "maxResultCount", 20,
                "languageCode", "ko",
                "regionCode", "JP",
                "locationRestriction", Map.of(
                        "circle", Map.of(
                                "center", Map.of("latitude", lat, "longitude", lng),
                                "radius", (double) radiusMeters
                        )
                )
        );
        return restClient.post()
                .uri("/places:searchNearby")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", PLACES_FIELD_MASK)
                .body(body)
                .retrieve()
                .body(PlacesSearchResponse.class);
    }

    private PlacesSearchResponse callSearchText(FoodMood mood, GeoCalculator.BoundingBox box) {
        Map<String, Object> body = Map.of(
                "textQuery", mood.getTextQueryJa(),
                "openNow", true,
                "pageSize", 20,
                "languageCode", "ko",
                "regionCode", "JP",
                "locationRestriction", Map.of(
                        "rectangle", Map.of(
                                "low", Map.of("latitude", box.minLat(), "longitude", box.minLng()),
                                "high", Map.of("latitude", box.maxLat(), "longitude", box.maxLng())
                        )
                )
        );
        return restClient.post()
                .uri("/places:searchText")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", PLACES_FIELD_MASK)
                .body(body)
                .retrieve()
                .body(PlacesSearchResponse.class);
    }

    private NormalizedUpstreamPlace mapPlace(RawPlace p, FoodMood requestedMood) {
        if (p == null || p.id() == null || p.location() == null) {
            return null;
        }
        if (p.photos() == null || p.photos().isEmpty()) {
            return null;
        }
        List<String> photoRefs = p.photos().stream()
                .map(RawPhoto::name)
                .filter(n -> n != null && !n.isBlank())
                .limit(3)
                .toList();
        if (photoRefs.isEmpty()) {
            return null;
        }

        String displayText = (p.displayName() != null && p.displayName().text() != null)
                ? p.displayName().text()
                : "이름 없는 식당";

        FoodMood classified = FoodMood.classifyFromPlace(requestedMood, p.primaryType(), p.types(), displayText);
        String address = p.shortFormattedAddress() != null && !p.shortFormattedAddress().isBlank()
                ? p.shortFormattedAddress()
                : (p.formattedAddress() != null ? p.formattedAddress() : "Tokyo");

        List<OpeningPeriod> periods = extractPeriods(p.regularOpeningHours(), p.currentOpeningHours());
        Boolean openNow = p.currentOpeningHours() != null ? p.currentOpeningHours().openNow() : null;

        return new NormalizedUpstreamPlace(
                p.id(),
                displayText,
                displayText,
                classified.getId(),
                p.location().latitude(),
                p.location().longitude(),
                p.rating() != null ? p.rating() : 0.0,
                p.userRatingCount() != null ? p.userRatingCount() : 0,
                mapPriceLevel(p.priceLevel()),
                address,
                photoRefs,
                periods,
                openNow
        );
    }

    private List<OpeningPeriod> extractPeriods(RawOpeningHours regular, RawOpeningHours current) {
        RawOpeningHours source = (regular != null && regular.periods() != null && !regular.periods().isEmpty())
                ? regular
                : current;
        if (source == null || source.periods() == null) {
            return List.of();
        }
        List<OpeningPeriod> periods = new ArrayList<>();
        for (RawPeriod rp : source.periods()) {
            if (rp == null || rp.open() == null || rp.open().day() == null) {
                continue;
            }
            Integer closeDay = rp.close() != null ? rp.close().day() : null;
            Integer closeHour = rp.close() != null ? rp.close().hour() : null;
            Integer closeMin = rp.close() != null ? rp.close().minute() : null;
            periods.add(new OpeningPeriod(
                    rp.open().day(),
                    rp.open().hour() != null ? rp.open().hour() : 0,
                    rp.open().minute() != null ? rp.open().minute() : 0,
                    closeDay,
                    closeHour,
                    closeMin
            ));
        }
        return periods;
    }

    private String mapPriceLevel(String priceLevel) {
        if (priceLevel == null) {
            return null;
        }
        return switch (priceLevel) {
            case "PRICE_LEVEL_INEXPENSIVE" -> "¥1,000 이하";
            case "PRICE_LEVEL_MODERATE" -> "¥1,000~2,500";
            case "PRICE_LEVEL_EXPENSIVE" -> "¥3,000~6,000";
            case "PRICE_LEVEL_VERY_EXPENSIVE" -> "¥7,000 이상";
            default -> null;
        };
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlacesSearchResponse(List<RawPlace> places) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPlace(
            String id,
            RawLocalizedText displayName,
            String primaryType,
            List<String> types,
            RawLatLng location,
            Double rating,
            Integer userRatingCount,
            String priceLevel,
            RawOpeningHours currentOpeningHours,
            RawOpeningHours regularOpeningHours,
            List<RawPhoto> photos,
            String shortFormattedAddress,
            String formattedAddress
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawLocalizedText(String text, String languageCode) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawLatLng(double latitude, double longitude) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawOpeningHours(Boolean openNow, String nextCloseTime, List<RawPeriod> periods) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPeriod(RawPoint open, RawPoint close) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPoint(Integer day, Integer hour, Integer minute) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPhoto(String name) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PhotoMediaResponse(String name, String photoUri) {}
}
