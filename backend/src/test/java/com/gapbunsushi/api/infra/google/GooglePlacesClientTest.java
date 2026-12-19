package com.gapbunsushi.api.infra.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.service.GeoCalculator;
import com.gapbunsushi.api.infra.google.GooglePlacesClient.NormalizedUpstreamPlace;
import com.gapbunsushi.api.infra.google.GooglePlacesClient.UpstreamPlaces;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class GooglePlacesClientTest {

    private static final String BASE = "https://places.googleapis.com/v1";
    private static final String NO_PLACES = "{}";
    // 2026-12-19 (토) 03:00 JST. UTC 로는 아직 18일이므로 날짜를 도쿄 기준으로 잡는지도 함께 확인된다.
    private static final Instant SATURDAY_IN_TOKYO = Instant.parse("2026-12-18T18:00:00Z");

    private MockRestServiceServer server;
    private RestClient restClient;
    private GooglePlacesClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        restClient = builder.build();
        client = clientWithTextPages(2);
    }

    @Test
    void photoMediaRequestKeepsSlashesInPhotoReference() {
        String ref = "places/ChIJabc123/photos/Af18TIpy-O8n_O";
        server.expect(requestTo(BASE + "/" + ref + "/media?maxWidthPx=720&skipHttpRedirect=true&key=test-key"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"name\":\"" + ref + "/media\",\"photoUri\":\"https://lh3.googleusercontent.com/x\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.resolvePhotoUri(ref, 720)).isEqualTo("https://lh3.googleusercontent.com/x");
        server.verify();
    }

    @Test
    void nearbySearchExcludesNonFoodPrimaryTypesAndClassifiesByPrimaryType() {
        expectSearch("searchNearby", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchNearby", "ko")
                .andExpect(jsonPath("$.includedTypes", hasItems("restaurant", "noodle_shop", "meal_takeaway")))
                .andExpect(jsonPath("$.excludedPrimaryTypes", hasItems("hotel", "cafe", "coffee_shop")))
                .andExpect(jsonPath("$.includedPrimaryTypes").doesNotExist())
                .andRespond(withSuccess("""
                        {"places":[
                          {"id":"sushiro","displayName":{"text":"스시로 신주쿠 히가시구치점"},
                           "primaryType":"sushi_restaurant",
                           "types":["sushi_restaurant","ramen_restaurant","japanese_restaurant","restaurant"],
                           "location":{"latitude":35.6905,"longitude":139.7010},
                           "rating":4.1,"userRatingCount":1267,
                           "photos":[{"name":"places/sushiro/photos/p1"}]},
                          {"id":"golden-gai","displayName":{"text":"신주쿠 골든가이"},
                           "primaryType":"tourist_attraction",
                           "types":["tourist_attraction","ramen_restaurant","restaurant"],
                           "location":{"latitude":35.6940,"longitude":139.7040},
                           "rating":4.3,"userRatingCount":13379,
                           "photos":[{"name":"places/golden-gai/photos/p1"}]},
                          {"id":"hotel","displayName":{"text":"호텔 그레이스리 신주쿠"},
                           "primaryType":"hotel",
                           "types":["hotel","restaurant"],
                           "location":{"latitude":35.6950,"longitude":139.7020},
                           "rating":4.3,"userRatingCount":6528,
                           "photos":[{"name":"places/hotel/photos/p1"}]}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var places = fetch(FoodMood.ALL);

        assertThat(places).extracting(NormalizedUpstreamPlace::placeId)
                .containsExactly("sushiro");
        assertThat(places.get(0).category()).isEqualTo("sushi");
        server.verify();
    }

    @Test
    void foodPlaceCheckFallsBackToSecondaryTypesWhenPrimaryTypeMissing() {
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, "hot_pot_restaurant", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, "noodle_shop", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, "bar", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, "shopping_mall", List.of("restaurant"))).isFalse();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, null, List.of("restaurant", "food"))).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, null, List.of("point_of_interest"))).isFalse();
    }

    @Test
    void tellsWhenTheDailyQuotaResets() {
        expectSearch("searchNearby", "ja").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        expectSearch("searchNearby", "ko").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> fetch(FoodMood.ALL))
                .isInstanceOf(UpstreamPlacesException.class)
                .hasMessageContaining("한도")
                .hasMessageContaining("17:00");

        // 미국 서머타임 기간에는 한 시간 이르다
        server.reset();
        expectSearch("searchNearby", "ja").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        expectSearch("searchNearby", "ko").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        var box = new GeoCalculator().boundingBox(35.6896, 139.7006, 1200);
        assertThatThrownBy(() -> client.fetchPlaces(
                35.6896, 139.7006, 1200, FoodMood.ALL, box, Instant.parse("2026-07-01T03:00:00Z")
        )).hasMessageContaining("16:00");
    }

    @Test
    void cafesAreAcceptedOnlyByTheCafeSearch() {
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.CAFE, "coffee_shop", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.CAFE, "dessert_restaurant", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.CAFE, "ramen_restaurant", List.of("cafe"))).isFalse();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.ALL, "cafe", List.of("restaurant"))).isFalse();
        assertThat(GooglePlacesClient.isFoodPlace(FoodMood.DONBURI, "dessert_restaurant", List.of())).isFalse();
    }

    @Test
    void searchesByPrimaryTypeWhenTheMoodHasNoTextQuery() {
        for (String language : List.of("ja", "ko")) {
            expectSearch("searchNearby", language)
                    .andExpect(jsonPath("$.includedPrimaryTypes", hasItems("japanese_curry_restaurant", "bistro")))
                    .andExpect(jsonPath("$.includedTypes").doesNotExist())
                    .andExpect(jsonPath("$.excludedPrimaryTypes").doesNotExist())
                    .andRespond(json(NO_PLACES));
        }

        assertThat(fetch(FoodMood.WESTERN)).isEmpty();
        server.verify();
    }

    @Test
    void reportsANearbySearchAsTruncatedOnlyWhenItReturnsTheMaximum() {
        assertThat(isNearbyTruncated(20)).isTrue();
        server.reset();
        assertThat(isNearbyTruncated(19)).isFalse();
    }

    @Test
    void reportsATextSearchAsTruncatedWhenPagesAreLeft() {
        GooglePlacesClient onePage = clientWithTextPages(1);
        expectSearch("searchText", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchText", "ko")
                .andRespond(json("{\"places\":[" + place("a", "") + "],\"nextPageToken\":\"ko-2\"}"));
        assertThat(search(onePage, FoodMood.RAMEN).truncated()).isTrue();

        server.reset();
        expectSearch("searchText", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchText", "ko").andRespond(json("{\"places\":[" + place("a", "") + "]}"));
        assertThat(search(onePage, FoodMood.RAMEN).truncated()).isFalse();
    }

    @Test
    void textSearchCollectsClosedPlacesTooAndStopsAtTheConfiguredPageLimit() {
        expectSearch("searchText", "ko")
                .andExpect(jsonPath("$.openNow").doesNotExist())
                .andExpect(jsonPath("$.pageToken").doesNotExist())
                .andExpect(header("X-Goog-FieldMask", containsString("places.businessStatus")))
                .andExpect(header("X-Goog-FieldMask", containsString("nextPageToken")))
                .andRespond(json("{\"places\":[" + place("a", "") + "],\"nextPageToken\":\"ko-2\"}"));
        expectSearch("searchText", "ko")
                .andExpect(jsonPath("$.pageToken").value("ko-2"))
                .andExpect(jsonPath("$.textQuery").value(FoodMood.RAMEN.getTextQueryJa()))
                .andRespond(json("{\"places\":[" + place("b", "") + "],\"nextPageToken\":\"ko-3\"}"));
        expectSearch("searchText", "ja").andRespond(json(NO_PLACES));

        assertThat(fetch(FoodMood.RAMEN)).extracting(NormalizedUpstreamPlace::placeId).containsExactly("a", "b");
        server.verify();
    }

    @Test
    void keepsEarlierPagesWhenALaterPageFails() {
        expectSearch("searchText", "ko")
                .andExpect(jsonPath("$.pageToken").doesNotExist())
                .andRespond(json("{\"places\":[" + place("a", "") + "],\"nextPageToken\":\"ko-2\"}"));
        expectSearch("searchText", "ko")
                .andExpect(jsonPath("$.pageToken").value("ko-2"))
                .andRespond(withServerError());
        expectSearch("searchText", "ja").andRespond(json(NO_PLACES));

        var found = search(client, FoodMood.RAMEN);

        assertThat(found.places()).extracting(NormalizedUpstreamPlace::placeId).containsExactly("a");
        assertThat(found.truncated()).isTrue();
        server.verify();
    }

    @Test
    void fillsLocalNameFromANameOnlyJapaneseSearch() {
        expectSearch("searchNearby", "ko")
                .andRespond(json("{\"places\":[" + place("a", "") + "," + place("b", "") + "]}"));
        expectSearch("searchNearby", "ja")
                .andExpect(header("X-Goog-FieldMask", "places.id,places.displayName"))
                .andRespond(json("{\"places\":[{\"id\":\"a\",\"displayName\":{\"text\":\"風雲児\",\"languageCode\":\"ja\"}}]}"));

        var places = fetch(FoodMood.ALL);

        assertThat(places).extracting(NormalizedUpstreamPlace::nameKo).containsExactly("식당 a", "식당 b");
        assertThat(places).extracting(NormalizedUpstreamPlace::nameLocal).containsExactly("風雲児", null);
        server.verify();
    }

    @Test
    void classifiesByTheJapaneseNameWhenTheDisplayNameHasNoClue() {
        String generic = place("a", "").replace("ramen_restaurant", "japanese_restaurant");
        expectSearch("searchNearby", "ko").andRespond(json("{\"places\":[" + generic + "]}"));
        expectSearch("searchNearby", "ja")
                .andRespond(json("{\"places\":[{\"id\":\"a\",\"displayName\":{\"text\":\"博多しゃぶしゃぶ彩\"}}]}"));

        assertThat(fetch(FoodMood.ALL)).extracting(NormalizedUpstreamPlace::category).containsExactly("hotpot");
    }

    @Test
    void tellsWhichPlacesOfAMenuSearchSellAnotherDish() {
        String sushi = place("sushi", "").replace("ramen_restaurant", "sushi_restaurant");
        String anyJapanese = place("any", "").replace("ramen_restaurant", "japanese_restaurant");
        expectSearch("searchText", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchText", "ko")
                .andRespond(json("{\"places\":[" + place("ramen", "") + "," + sushi + "," + anyJapanese + "]}"));

        assertThat(fetch(FoodMood.RAMEN))
                .extracting(NormalizedUpstreamPlace::category, NormalizedUpstreamPlace::belongsToRequestedMood)
                .containsExactly(tuple("ramen", true), tuple("sushi", false), tuple("ramen", true));
    }

    @Test
    void japaneseNameFailureKeepsResultsButKoreanSearchFailureIsReported() {
        expectSearch("searchNearby", "ja").andRespond(withServerError());
        expectSearch("searchNearby", "ko").andRespond(json("{\"places\":[" + place("a", "") + "]}"));
        assertThat(fetch(FoodMood.ALL)).extracting(NormalizedUpstreamPlace::placeId).containsExactly("a");

        server.reset();
        expectSearch("searchNearby", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchNearby", "ko").andRespond(withServerError());
        assertThatThrownBy(() -> fetch(FoodMood.ALL)).isInstanceOf(UpstreamPlacesException.class);
    }

    @Test
    void mapsCurrentHoursToDatesInTheSevenDayWindow() {
        var place = fetchSingle("""
                "currentOpeningHours":{"openNow":true,"periods":[
                  {"open":{"day":6,"hour":0,"minute":0,"truncated":true},"close":{"day":6,"hour":2,"minute":0}},
                  {"open":{"day":6,"hour":11,"minute":30},"close":{"day":6,"hour":22,"minute":0}},
                  {"open":{"day":1,"hour":18,"minute":0},"close":{"day":2,"hour":1,"minute":0}},
                  {"open":{"day":5,"hour":18,"minute":0},"close":{"day":5,"hour":23,"minute":59,"truncated":true}}
                ]},
                "regularOpeningHours":{"periods":[
                  {"open":{"day":5,"hour":18,"minute":0},"close":{"day":6,"hour":2,"minute":0}}
                ]}""");

        assertThat(place.datedPeriods()).containsExactly(
                period("2026-12-19T00:00", "2026-12-19T02:00"),
                period("2026-12-19T11:30", "2026-12-19T22:00"),
                period("2026-12-21T18:00", "2026-12-22T01:00"),
                period("2026-12-25T18:00", null)
        );
        assertThat(place.openingPeriods()).hasSize(1);
    }

    @Test
    void usesTheDatesGoogleSendsWhenMidnightPassesDuringTheRequest() {
        // 토요일에 보낸 요청에 Google 이 자정을 넘겨 일요일부터 다음 토요일까지의 영업시간을 돌려준 경우다
        var place = fetchSingle("""
                "currentOpeningHours":{"openNow":false,"periods":[
                  {"open":{"day":0,"hour":17,"minute":0,"date":{"year":2026,"month":12,"day":20}},
                   "close":{"day":1,"hour":2,"minute":0,"date":{"year":2026,"month":12,"day":21}}},
                  {"open":{"day":6,"hour":17,"minute":0,"date":{"year":2026,"month":12,"day":26}},
                   "close":{"day":6,"hour":23,"minute":59,"truncated":true,"date":{"year":2026,"month":12,"day":26}}}
                ]}""");

        assertThat(place.datedPeriods()).containsExactly(
                period("2026-12-20T17:00", "2026-12-21T02:00"),
                period("2026-12-26T17:00", null)
        );
    }

    @Test
    void treatsCurrentHoursWithoutPeriodsAsClosedForTheWholeWindow() {
        var place = fetchSingle("""
                "currentOpeningHours":{"openNow":false},
                "regularOpeningHours":{"periods":[
                  {"open":{"day":6,"hour":11,"minute":0},"close":{"day":6,"hour":22,"minute":0}}
                ]}""");

        assertThat(place.datedPeriods()).isNotNull().isEmpty();
        assertThat(place.openingPeriods()).hasSize(1);
    }

    @Test
    void leavesDatedPeriodsUnknownWhenCurrentHoursAreMissing() {
        assertThat(fetchSingle("\"regularOpeningHours\":{\"periods\":[]}").datedPeriods()).isNull();
    }

    @Test
    void keepsAlwaysOpenPlacesOpenFromToday() {
        var withoutClose = fetchSingle("""
                "currentOpeningHours":{"openNow":true,"periods":[{"open":{"day":0,"hour":0,"minute":0}}]}""");
        assertThat(withoutClose.datedPeriods()).containsExactly(period("2026-12-19T00:00", null));

        server.reset();
        var truncatedAtBothEnds = fetchSingle("""
                "currentOpeningHours":{"openNow":true,"periods":[
                  {"open":{"day":6,"hour":0,"minute":0,"truncated":true},
                   "close":{"day":5,"hour":23,"minute":59,"truncated":true}}
                ]}""");
        assertThat(truncatedAtBothEnds.datedPeriods()).containsExactly(period("2026-12-19T00:00", null));
    }

    @Test
    void storesNoOpeningHoursForPlacesThatStoppedOperating() {
        var place = fetchSingle("""
                "businessStatus":"CLOSED_TEMPORARILY",
                "currentOpeningHours":{"openNow":true,"periods":[{"open":{"day":0,"hour":0,"minute":0}}]},
                "regularOpeningHours":{"periods":[{"open":{"day":0,"hour":0,"minute":0}}]}""");

        assertThat(place.openingPeriods()).isEmpty();
        assertThat(place.datedPeriods()).isNotNull().isEmpty();
        assertThat(place.openNowSnapshot()).isFalse();
    }

    @Test
    void doesNotNameACityWhenGoogleReturnsNoAddress() {
        assertThat(fetchSingle("").shortAddress()).isEqualTo("주소 정보 없음");
    }

    private ResponseActions expectSearch(String operation, String language) {
        return server.expect(requestTo(BASE + "/places:" + operation))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.languageCode").value(language));
    }

    private static ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }

    private GooglePlacesClient clientWithTextPages(int maxPages) {
        return new GooglePlacesClient(restClient, "test-key", maxPages, Runnable::run);
    }

    private List<NormalizedUpstreamPlace> fetch(FoodMood mood) {
        return search(client, mood).places();
    }

    private static UpstreamPlaces search(GooglePlacesClient searchingClient, FoodMood mood) {
        var box = new GeoCalculator().boundingBox(35.6896, 139.7006, 1200);
        return searchingClient.fetchPlaces(35.6896, 139.7006, 1200, mood, box, SATURDAY_IN_TOKYO);
    }

    /** 식당이 아닌 장소도 결과 20칸을 차지하므로 걸러 내기 전의 수로 판단해야 한다. */
    private boolean isNearbyTruncated(int returnedPlaces) {
        String places = IntStream.range(0, returnedPlaces)
                .mapToObj(i -> i == 0 ? "{\"id\":\"hall\",\"primaryType\":\"event_venue\"}" : place("p" + i, ""))
                .collect(Collectors.joining(","));
        expectSearch("searchNearby", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchNearby", "ko").andRespond(json("{\"places\":[" + places + "]}"));
        return search(client, FoodMood.ALL).truncated();
    }

    private NormalizedUpstreamPlace fetchSingle(String extraFields) {
        expectSearch("searchNearby", "ja").andRespond(json(NO_PLACES));
        expectSearch("searchNearby", "ko").andRespond(json("{\"places\":[" + place("a", extraFields) + "]}"));
        var places = fetch(FoodMood.ALL);
        assertThat(places).hasSize(1);
        return places.get(0);
    }

    private static String place(String id, String extraFields) {
        return """
                {"id":"%1$s","displayName":{"text":"식당 %1$s","languageCode":"ko"},"primaryType":"ramen_restaurant",
                 "location":{"latitude":35.6905,"longitude":139.7010},"rating":4.1,"userRatingCount":120,
                 "photos":[{"name":"places/%1$s/photos/p1"}]%2$s}
                """.formatted(id, extraFields.isBlank() ? "" : "," + extraFields);
    }

    private static DatedOpeningPeriod period(String opensAt, String closesAt) {
        return new DatedOpeningPeriod(
                LocalDateTime.parse(opensAt), closesAt == null ? null : LocalDateTime.parse(closesAt)
        );
    }
}
