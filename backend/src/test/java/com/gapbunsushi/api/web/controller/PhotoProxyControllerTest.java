package com.gapbunsushi.api.web.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-mem")
class PhotoProxyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void blocksSsrfAndMalformedRefsWith400BadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/photos")
                        .param("ref", "http://169.254.169.254/latest/meta-data"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_PARAMS")));

        mockMvc.perform(get("/api/v1/photos")
                        .param("ref", "places/../secret/photos/123"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void redirectsValidMockRefWith24HourPublicCacheControl() throws Exception {
        mockMvc.perform(get("/api/v1/photos")
                        .param("ref", "mock/ramen/1")
                        .param("w", "720"))
                .andExpect(status().isFound())
                .andExpect(header().string("Cache-Control", containsString("max-age=86400")))
                .andExpect(header().string("Location", containsString("https://images.unsplash.com/")));
    }
}
