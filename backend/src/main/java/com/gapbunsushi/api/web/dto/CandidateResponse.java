package com.gapbunsushi.api.web.dto;

import java.util.List;

public record CandidateResponse(
        String dataMode,
        boolean cacheHit,
        long serverElapsedMs,
        QueryContext context,
        int depth,
        int remaining,
        List<CandidateItemDto> candidates
) {
    public record QueryContext(
            double lat,
            double lng,
            int radius,
            String mood
    ) {
    }
}
