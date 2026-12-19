package com.gapbunsushi.api.domain.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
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
    private static final TypeReference<List<DatedOpeningPeriod>> DATED_PERIOD_LIST_TYPE = new TypeReference<>() {};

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

    /** null 은 Google 이 날짜별 영업시간을 제공하지 않았다는 뜻이므로 빈 배열로 바꾸지 않고 그대로 둔다. */
    public String writeDatedPeriods(List<DatedOpeningPeriod> periods) {
        if (periods == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(periods);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize dated opening periods", e);
        }
    }

    public List<DatedOpeningPeriod> readDatedPeriods(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, DATED_PERIOD_LIST_TYPE);
        } catch (JsonProcessingException e) {
            // 알 수 없는 영업시간을 영업 중으로 보이지 않게 휴무로 다룬다
            log.warn("dated opening periods JSON 해석 실패: {}", e.getOriginalMessage());
            return Collections.emptyList();
        }
    }
}
