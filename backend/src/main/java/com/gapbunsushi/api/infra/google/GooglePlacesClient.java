package com.gapbunsushi.api.infra.google;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import com.gapbunsushi.api.domain.service.GeoCalculator;
import com.gapbunsushi.api.domain.service.TokyoOpeningHoursEvaluator;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GooglePlacesClient {

    private static final Logger log = LoggerFactory.getLogger(GooglePlacesClient.class);

    private static final String PLACES_FIELD_MASK = String.join(",",
            "places.id",
            "places.displayName",
            "places.businessStatus",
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
    private static final String NAMES_FIELD_MASK = "places.id,places.displayName";

    private static final RawOpeningHours CLOSED_HOURS = new RawOpeningHours(false, null, List.of());

    private static final int MAX_NEARBY_RESULTS = 20;
    /** Google 의 하루 할당량은 미국 태평양 시간 자정에 초기화된다. */
    private static final ZoneId QUOTA_ZONE = ZoneId.of("America/Los_Angeles");

    // 전체 검색의 includedTypes 는 보조 타입까지 맞춰 보므로, 식당가를 품은 호텔, 백화점, 관광지와 카페가 결과 20칸을 차지한다.
    // 요청 단계에서 대표 타입으로 한 번 빼고, 응답 단계에서 대표 타입이 식당인지 다시 본다.
    private static final List<String> EXCLUDED_PRIMARY_TYPES = Stream.concat(
            Stream.of(
                    "hotel", "lodging", "tourist_attraction", "shopping_mall", "department_store",
                    "movie_theater", "train_station", "store", "convenience_store", "supermarket"
            ),
            FoodMood.CAFE.getPlaceTypes().stream()
    ).toList();
    private static final Set<String> FOOD_PRIMARY_TYPES = Set.of(
            "restaurant", "food_court", "cafeteria", "diner", "bistro", "deli", "steak_house", "noodle_shop",
            "sandwich_shop", "salad_shop", "kebab_shop", "hot_dog_stand", "meal_takeaway",
            "bar", "pub", "bar_and_grill", "wine_bar", "gastropub", "brewpub", "irish_pub", "beer_garden"
    );

    private final RestClient restClient;
    private final String apiKey;
    private final int textSearchMaxPages;
    private final Executor executor;

    public GooglePlacesClient(
            RestClient googlePlacesRestClient,
            @Value("${app.places.api-key:}") String apiKey,
            @Value("${app.places.text-search-max-pages:1}") int textSearchMaxPages,
            @Qualifier("applicationTaskExecutor") Executor executor
    ) {
        this.restClient = googlePlacesRestClient;
        this.apiKey = apiKey;
        this.textSearchMaxPages = Math.max(1, textSearchMaxPages);
        this.executor = executor;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * nameLocal 이 null 이면 일본어 이름을 받지 못한 식당이다.
     * belongsToRequestedMood 가 false 면 검색한 카테고리와 다른 음식을 파는 식당이다.
     * datedPeriods 가 null 이면 Google 이 날짜별 영업시간을 제공하지 않은 식당이다.
     */
    public record NormalizedUpstreamPlace(
            String placeId,
            String nameKo,
            String nameLocal,
            String category,
            boolean belongsToRequestedMood,
            double lat,
            double lng,
            double rating,
            int userRatingCount,
            String priceLabel,
            String shortAddress,
            List<String> photoRefs,
            List<OpeningPeriod> openingPeriods,
            Boolean openNowSnapshot,
            List<DatedOpeningPeriod> datedPeriods
    ) {
    }

    /** truncated 는 Google 이 결과를 다 돌려주지 못해 같은 범위에 식당이 더 있을 수 있다는 뜻이다. */
    public record UpstreamPlaces(List<NormalizedUpstreamPlace> places, boolean truncated) {
    }

    private record RawPlaces(List<RawPlace> places, boolean truncated) {
    }

    public UpstreamPlaces fetchPlaces(
            double centerLat,
            double centerLng,
            int radiusMeters,
            FoodMood mood,
            GeoCalculator.BoundingBox boundingBox,
            Instant now
    ) {
        if (!isConfigured()) {
            return new UpstreamPlaces(List.of(), false);
        }
        BiFunction<String, String, RawPlaces> search = (mood.getTextQueryJa() == null)
                ? (language, fields) -> searchNearby(centerLat, centerLng, radiusMeters, mood, language, fields)
                : (language, fields) -> searchText(mood, boundingBox, language, fields);

        // Place 리소스에는 현지어 상호명 필드가 없어 같은 검색을 일본어로 한 번 더 보낸다
        CompletableFuture<Map<String, String>> japaneseNames =
                CompletableFuture.supplyAsync(() -> fetchJapaneseNames(search), executor);
        RawPlaces rawPlaces;
        try {
            rawPlaces = search.apply("ko", PLACES_FIELD_MASK);
        } catch (RestClientException ex) {
            log.warn("{} 검색 실패: {}", mood.getId(), ex.getMessage());
            throw new UpstreamPlacesException(failureMessage(ex, now), ex);
        }

        Map<String, String> localNames = japaneseNames.join();
        LocalDate today = LocalDate.ofInstant(now, TokyoOpeningHoursEvaluator.TOKYO_ZONE);
        List<NormalizedUpstreamPlace> result = new ArrayList<>();
        for (RawPlace place : rawPlaces.places()) {
            NormalizedUpstreamPlace mapped = mapPlace(place, mood, localNames, today);
            if (mapped != null) {
                result.add(mapped);
            }
        }
        return new UpstreamPlaces(result, rawPlaces.truncated());
    }

    private static String failureMessage(RestClientException ex, Instant now) {
        if (ex instanceof HttpClientErrorException.TooManyRequests) {
            LocalTime resetsAt = now.atZone(QUOTA_ZONE).toLocalDate().plusDays(1).atStartOfDay(QUOTA_ZONE)
                    .withZoneSameInstant(TokyoOpeningHoursEvaluator.TOKYO_ZONE)
                    .toLocalTime();
            return "Google 장소 검색 한도를 모두 사용했습니다. 하루 한도는 " + resetsAt + "에 초기화됩니다.";
        }
        return "주변 식당 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.";
    }

    public String resolvePhotoUri(String photoRef, int maxWidthPx) {
        if (!isConfigured()) {
            throw new UpstreamPlacesException("Google Places API key is not configured", null);
        }
        try {
            // photoRef 는 "places/{id}/photos/{id}" 경로 그대로 붙여야 한다.
            // URI 변수로 넣으면 슬래시가 %2F 로 인코딩되어 Google 이 404 를 돌려준다.
            // (컨트롤러가 허용 경로 정규식으로 이미 검증한 값만 들어온다)
            PhotoMediaResponse res = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/" + photoRef + "/media")
                            .queryParam("maxWidthPx", maxWidthPx)
                            .queryParam("skipHttpRedirect", true)
                            .queryParam("key", apiKey)
                            .build())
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

    /** 이름은 부가 정보이므로 실패해도 식당 목록은 그대로 돌려준다. */
    private Map<String, String> fetchJapaneseNames(BiFunction<String, String, RawPlaces> search) {
        Map<String, String> names = new HashMap<>();
        try {
            for (RawPlace place : search.apply("ja", NAMES_FIELD_MASK).places()) {
                String name = place.displayName() != null ? place.displayName().text() : null;
                if (place.id() != null && name != null && !name.isBlank()) {
                    names.put(place.id(), name);
                }
            }
        } catch (RestClientException ex) {
            log.warn("일본어 상호명 수집 실패: {}", ex.getMessage());
        }
        return names;
    }

    private RawPlaces searchNearby(
            double lat, double lng, int radiusMeters, FoodMood mood, String languageCode, String fieldMask
    ) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "maxResultCount", MAX_NEARBY_RESULTS,
                "languageCode", languageCode,
                "regionCode", "JP",
                "locationRestriction", Map.of(
                        "circle", Map.of(
                                "center", Map.of("latitude", lat, "longitude", lng),
                                "radius", (double) radiusMeters
                        )
                )
        ));
        if (mood == FoodMood.ALL) {
            body.put("includedTypes", mood.getPlaceTypes());
            body.put("excludedPrimaryTypes", EXCLUDED_PRIMARY_TYPES);
        } else {
            body.put("includedPrimaryTypes", mood.getPlaceTypes());
        }
        List<RawPlace> places = placesOf(postSearch("/places:searchNearby", fieldMask, body));
        return new RawPlaces(places, places.size() >= MAX_NEARBY_RESULTS);
    }

    /**
     * 결과를 며칠 동안 재사용하므로 openNow 조건을 걸지 않는다.
     * 걸면 수집할 때 닫혀 있던 식당이 문을 연 뒤에도 나오지 않는다.
     */
    private RawPlaces searchText(
            FoodMood mood, GeoCalculator.BoundingBox box, String languageCode, String fieldMask
    ) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "textQuery", mood.getTextQueryJa(),
                "pageSize", 20,
                "languageCode", languageCode,
                "regionCode", "JP",
                "locationRestriction", Map.of(
                        "rectangle", Map.of(
                                "low", Map.of("latitude", box.minLat(), "longitude", box.minLng()),
                                "high", Map.of("latitude", box.maxLat(), "longitude", box.maxLng())
                        )
                )
        ));
        List<RawPlace> places = new ArrayList<>();
        for (int page = 1; page <= textSearchMaxPages; page++) {
            PlacesSearchResponse response;
            try {
                response = postSearch("/places:searchText", fieldMask + ",nextPageToken", body);
            } catch (RestClientException ex) {
                if (page == 1) {
                    throw ex;
                }
                log.warn("{} 검색 {}쪽 수집 실패, 앞 쪽 결과만 사용: {}", mood.getId(), page, ex.getMessage());
                break;
            }
            places.addAll(placesOf(response));
            if (response == null || response.nextPageToken() == null || response.nextPageToken().isBlank()) {
                return new RawPlaces(places, false);
            }
            body.put("pageToken", response.nextPageToken());
        }
        return new RawPlaces(places, true);
    }

    private PlacesSearchResponse postSearch(String path, String fieldMask, Map<String, Object> body) {
        return restClient.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", fieldMask)
                .body(body)
                .retrieve()
                .body(PlacesSearchResponse.class);
    }

    private static List<RawPlace> placesOf(PlacesSearchResponse response) {
        return response != null && response.places() != null ? response.places() : List.of();
    }

    private NormalizedUpstreamPlace mapPlace(
            RawPlace p, FoodMood requestedMood, Map<String, String> localNames, LocalDate today
    ) {
        if (p == null || p.id() == null || p.location() == null) {
            return null;
        }
        if (!isFoodPlace(requestedMood, p.primaryType(), p.types())) {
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

        // 표시용 이름은 한국어로 요청해도 영어 등으로 올 수 있어 일본어 간판 이름을 함께 본다
        String localName = localNames.get(p.id());
        FoodMood classified = FoodMood.classifyFromPlace(
                requestedMood, p.primaryType(), p.types(), displayText, localName
        );
        String address = p.shortFormattedAddress() != null && !p.shortFormattedAddress().isBlank()
                ? p.shortFormattedAddress()
                : (p.formattedAddress() != null ? p.formattedAddress() : "주소 정보 없음");

        // 휴업이나 폐업이면 영업 구간 없이 저장해 이전에 수집한 영업시간까지 덮어쓴다
        boolean operating = p.businessStatus() == null || "OPERATIONAL".equals(p.businessStatus());
        RawOpeningHours regular = operating ? p.regularOpeningHours() : CLOSED_HOURS;
        RawOpeningHours current = operating ? p.currentOpeningHours() : CLOSED_HOURS;

        return new NormalizedUpstreamPlace(
                p.id(),
                displayText,
                localName,
                classified.getId(),
                requestedMood.accepts(p.primaryType()),
                p.location().latitude(),
                p.location().longitude(),
                p.rating() != null ? p.rating() : 0.0,
                p.userRatingCount() != null ? p.userRatingCount() : 0,
                mapPriceLevel(p.priceLevel()),
                address,
                photoRefs,
                extractWeeklyPeriods(regular),
                current != null ? current.openNow() : null,
                extractDatedPeriods(current, today)
        );
    }

    /** 카페와 디저트 가게는 카페 검색에서만 받는다. 다른 검색에 섞이면 식사할 곳을 고르는 덱에 들어간다. */
    static boolean isFoodPlace(FoodMood requestedMood, String primaryType, List<String> types) {
        boolean isCafe = primaryType != null && FoodMood.CAFE.getPlaceTypes().contains(primaryType);
        if (requestedMood == FoodMood.CAFE || isCafe) {
            return requestedMood == FoodMood.CAFE && isCafe;
        }
        if (primaryType == null || primaryType.isBlank()) {
            // 대표 타입이 비어 오는 곳은 보조 타입에 restaurant 가 있으면 살린다
            return types != null && types.contains("restaurant");
        }
        return primaryType.endsWith("_restaurant") || FOOD_PRIMARY_TYPES.contains(primaryType);
    }

    private static List<OpeningPeriod> extractWeeklyPeriods(RawOpeningHours regular) {
        if (regular == null || regular.periods() == null) {
            return List.of();
        }
        List<OpeningPeriod> periods = new ArrayList<>();
        for (RawPeriod rp : regular.periods()) {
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

    /**
     * currentOpeningHours 는 요청일 0시부터 7일치라 요일마다 날짜가 하나로 정해진다.
     * 구간이 비어 있으면 7일 내내 휴무라는 뜻이다.
     */
    private static List<DatedOpeningPeriod> extractDatedPeriods(RawOpeningHours current, LocalDate today) {
        if (current == null) {
            return null;
        }
        if (current.periods() == null || current.periods().isEmpty()) {
            // 영업 중이라면서 구간이 없으면 앞뒤가 맞지 않으므로 주간 영업시간에 맡긴다
            return Boolean.TRUE.equals(current.openNow()) ? null : List.of();
        }
        List<DatedOpeningPeriod> periods = new ArrayList<>();
        for (RawPeriod rp : current.periods()) {
            if (rp == null || rp.open() == null || rp.open().day() == null) {
                continue;
            }
            RawPoint close = rp.close();
            if (close == null || close.day() == null) {
                // 닫는 시각이 없는 유일한 구간은 24시간 영업이며, 이때 여는 시각은 요일과 무관하게 일요일 0시로 온다
                boolean alwaysOpen = current.periods().size() == 1;
                periods.add(new DatedOpeningPeriod(alwaysOpen ? today.atStartOfDay() : toDateTime(rp.open(), today), null));
                continue;
            }
            LocalDateTime opensAt = toDateTime(rp.open(), today);
            LocalDateTime closesAt = toDateTime(close, today);
            // truncated 는 실제 마감이 7일 범위 밖이라 범위 끝에서 잘렸다는 표시다
            boolean closesPastWindow = Boolean.TRUE.equals(close.truncated()) || !closesAt.isAfter(opensAt);
            periods.add(new DatedOpeningPeriod(opensAt, closesPastWindow ? null : closesAt));
        }
        return periods;
    }

    private static LocalDateTime toDateTime(RawPoint point, LocalDate today) {
        return dateOf(point, today).atTime(
                point.hour() != null ? point.hour() : 0,
                point.minute() != null ? point.minute() : 0
        );
    }

    /**
     * 요청하는 사이에 일본이 자정을 넘기면 7일 범위가 today 의 다음 날부터 시작한다.
     * 요일로만 바꾸면 마지막 날이 일주일 앞으로 가므로 함께 온 날짜를 먼저 쓴다.
     */
    private static LocalDate dateOf(RawPoint point, LocalDate today) {
        RawDate date = point.date();
        if (date != null && date.year() > 0 && date.month() > 0 && date.day() > 0) {
            return LocalDate.of(date.year(), date.month(), date.day());
        }
        int googleToday = today.getDayOfWeek().getValue() % 7;
        return today.plusDays(Math.floorMod(point.day() - googleToday, 7));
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
    public record PlacesSearchResponse(List<RawPlace> places, String nextPageToken) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPlace(
            String id,
            RawLocalizedText displayName,
            String businessStatus,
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
    public record RawPoint(Integer day, Integer hour, Integer minute, Boolean truncated, RawDate date) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawDate(int year, int month, int day) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawPhoto(String name) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PhotoMediaResponse(String name, String photoUri) {}
}
