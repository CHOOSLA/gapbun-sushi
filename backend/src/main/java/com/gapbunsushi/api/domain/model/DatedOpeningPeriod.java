package com.gapbunsushi.api.domain.model;

import java.time.LocalDateTime;

/**
 * 날짜가 정해진 영업 구간 (Asia/Tokyo 현지 시각).
 * Google currentOpeningHours 의 7일치 구간에서 만들어 임시 휴무와 특별 영업시간이 반영되어 있다.
 * closesAt 이 null 이면 7일 범위가 끝날 때까지 영업이 이어진다.
 */
public record DatedOpeningPeriod(LocalDateTime opensAt, LocalDateTime closesAt) {
}
