package com.gapbunsushi.api.infra.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.service.GeoCalculator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GooglePlacesClientTest {

    private static final String BASE = "https://places.googleapis.com/v1";

    private MockRestServiceServer server;
    private GooglePlacesClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GooglePlacesClient(builder.build(), "test-key");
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
        server.expect(requestTo(BASE + "/places:searchNearby"))
                .andExpect(jsonPath("$.excludedPrimaryTypes[0]").value("hotel"))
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

        GeoCalculator geo = new GeoCalculator();
        var places = client.fetchPlaces(35.6896, 139.7006, 1200, FoodMood.ALL, geo.boundingBox(35.6896, 139.7006, 1200));

        assertThat(places).extracting(GooglePlacesClient.NormalizedUpstreamPlace::placeId)
                .containsExactly("sushiro");
        assertThat(places.get(0).category()).isEqualTo("sushi");
        server.verify();
    }

    @Test
    void foodPlaceCheckFallsBackToSecondaryTypesWhenPrimaryTypeMissing() {
        assertThat(GooglePlacesClient.isFoodPlace("hot_pot_restaurant", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace("bar", List.of())).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace("shopping_mall", List.of("restaurant"))).isFalse();
        assertThat(GooglePlacesClient.isFoodPlace(null, List.of("restaurant", "food"))).isTrue();
        assertThat(GooglePlacesClient.isFoodPlace(null, List.of("point_of_interest"))).isFalse();
    }
}
