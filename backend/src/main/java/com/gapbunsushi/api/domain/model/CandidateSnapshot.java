package com.gapbunsushi.api.domain.model;

import java.util.List;

/**
 * 한 위치와 반경에서 지금까지 모은 식당.
 * depth 와 remaining 은 반경에 걸치는 구역 가운데 수집한 수와 남은 수다.
 */
public record CandidateSnapshot(List<CachedRestaurantRecord> records, int depth, int remaining) {
}
