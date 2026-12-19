package com.gapbunsushi.api.web.controller;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import com.gapbunsushi.api.domain.model.CandidateSnapshot;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.github.benmanes.caffeine.cache.Cache;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-mem")
class CandidateControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private Cache<String, CandidateSnapshot> gridCandidatesCache;

    @Test
    void returnsOpenCandidatesWithinRadiusAndExcludesClosedOrPhotoLessPlaces() throws Exception {
        gridCandidatesCache.invalidateAll();
        // Insert a closed restaurant and a no-photo restaurant right at Shinjuku center
        restaurantRepository.save(new RestaurantEntity(
                "ChIJ_closed_test",
                "문닫은 식당",
                "閉店テスト",
                "ramen",
                35.6896,
                139.7006,
                4.8,
                500,
                "¥1,000",
                "Shinjuku",
                "[\"mock/ramen/1\"]",
                "[]",
                false,
                Instant.now()
        ));
        restaurantRepository.save(new RestaurantEntity(
                "ChIJ_nophoto_test",
                "사진없는 식당",
                "写真なしテスト",
                "ramen",
                35.6896,
                139.7006,
                4.9,
                500,
                "¥1,000",
                "Shinjuku",
                "[]",
                "[{\"openDay\":0,\"openHour\":0,\"openMinute\":0,\"closeDay\":null,\"closeHour\":null,\"closeMinute\":null}]",
                true,
                Instant.now()
        ));

        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6896")
                        .param("lng", "139.7006")
                        .param("radius", "800")
                        .param("mood", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates.length()", greaterThan(0)))
                .andExpect(jsonPath("$.candidates[*].isOpenNow", everyItem(is(true))))
                .andExpect(jsonPath("$.candidates[*].distanceMeters", everyItem(lessThanOrEqualTo(800))))
                .andExpect(jsonPath("$.candidates[*].id", not(hasItem("ChIJ_closed_test"))))
                .andExpect(jsonPath("$.candidates[*].id", not(hasItem("ChIJ_nophoto_test"))));
    }

    @Test
    void filtersBySpecificMoodAndRejectsInvalidRadius() throws Exception {
        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6896")
                        .param("lng", "139.7006")
                        .param("radius", "800")
                        .param("mood", "ramen"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates.length()", greaterThan(0)))
                .andExpect(jsonPath("$.candidates[*].category", everyItem(is("ramen"))));

        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6896")
                        .param("lng", "139.7006")
                        .param("radius", "9999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_PARAMS")));
    }

    @Test
    void seedModeHasNothingMoreToCollectAndRejectsNegativeDepth() throws Exception {
        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6896")
                        .param("lng", "139.7006")
                        .param("depth", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depth", is(0)))
                .andExpect(jsonPath("$.remaining", is(0)));

        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6896")
                        .param("lng", "139.7006")
                        .param("depth", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_PARAMS")));
    }

    @Test
    void servesHotCachedCandidatesInUnderTwentyMilliseconds() throws Exception {
        // Warm cache
        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6580")
                        .param("lng", "139.7016")
                        .param("radius", "800")
                        .param("mood", "all"))
                .andExpect(status().isOk());

        // Hot Caffeine hit must respond in <= 20ms serverElapsedMs
        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", "35.6580")
                        .param("lng", "139.7016")
                        .param("radius", "800")
                        .param("mood", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cacheHit", is(true)))
                .andExpect(jsonPath("$.serverElapsedMs", lessThanOrEqualTo(20)));
    }
}
