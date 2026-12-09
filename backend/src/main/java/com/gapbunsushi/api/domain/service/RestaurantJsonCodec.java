package com.gapbunsushi.api.domain.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class RestaurantJsonCodec {

    private static final Logger log = LoggerFactory.getLogger(RestaurantJsonCodec.class);

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<OpeningPeriod>> PERIOD_LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    public RestaurantJsonCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String writePhotoRefs(List<String> refs) {
        try {
            return objectMapper.writeValueAsString(refs == null ? List.of() : refs);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize photo refs", e);
        }
    }

    public List<String> readPhotoRefs(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("photo refs JSON 해석 실패: {}", e.getOriginalMessage());
            return Collections.emptyList();
        }
    }

    public String writeOpeningPeriods(List<OpeningPeriod> periods) {
        try {
            return objectMapper.writeValueAsString(periods == null ? List.of() : periods);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize opening periods", e);
        }
    }

    public List<OpeningPeriod> readOpeningPeriods(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json, PERIOD_LIST_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("opening periods JSON 해석 실패: {}", e.getOriginalMessage());
            return Collections.emptyList();
        }
    }
}
