package com.gapbunsushi.api.web.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.gapbunsushi.api.domain.model.HubPreset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-mem")
class PresetControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsHubsOfEachCity() throws Exception {
        mockMvc.perform(get("/api/v1/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presets[?(@.cityLabel == '도쿄')].id",
                        contains("shinjuku", "shibuya", "ginza", "tokyo_station", "asakusa", "akihabara")))
                .andExpect(jsonPath("$.presets[?(@.cityLabel == '후쿠오카')].id",
                        contains("tenjin", "daimyo", "imaizumi", "yakuin", "nakasu", "hakata_station")));
    }

    @ParameterizedTest
    @MethodSource("hubs")
    void everyHubHasCandidatesInSeedMode(HubPreset hub) throws Exception {
        mockMvc.perform(get("/api/v1/candidates")
                        .param("lat", String.valueOf(hub.lat()))
                        .param("lng", String.valueOf(hub.lng()))
                        .param("radius", "800"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates.length()", greaterThanOrEqualTo(3)));
    }

    static List<HubPreset> hubs() {
        return HubPreset.ALL_PRESETS;
    }
}
