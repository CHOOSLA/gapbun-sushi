package com.gapbunsushi.api.domain.model;

import java.util.List;

public record TokyoPreset(
        String id,
        String label,
        String subLabel,
        double lat,
        double lng
) {
    public static final List<TokyoPreset> ALL_PRESETS = List.of(
            new TokyoPreset("shinjuku", "신주쿠역", "가부키초, 니시신주쿠", 35.6896, 139.7006),
            new TokyoPreset("shibuya", "시부야역", "스크램블, 센타가이", 35.6580, 139.7016),
            new TokyoPreset("ginza", "긴자역", "긴자, 유라쿠초", 35.6712, 139.7650),
            new TokyoPreset("tokyo_station", "도쿄역", "마루노우치, 야에스", 35.6812, 139.7671),
            new TokyoPreset("asakusa", "아사쿠사", "카미나리몬, 센소지", 35.7111, 139.7964),
            new TokyoPreset("akihabara", "아키하바라역", "전기거리, 칸다", 35.6984, 139.7731)
    );
}
