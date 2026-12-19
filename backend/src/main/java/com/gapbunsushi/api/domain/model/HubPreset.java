package com.gapbunsushi.api.domain.model;

import java.util.List;

public record HubPreset(
        String id,
        String cityLabel,
        String label,
        String subLabel,
        double lat,
        double lng
) {
    public static final List<HubPreset> ALL_PRESETS = List.of(
            new HubPreset("shinjuku", "도쿄", "신주쿠역", "가부키초, 니시신주쿠", 35.6896, 139.7006),
            new HubPreset("shibuya", "도쿄", "시부야역", "스크램블, 센타가이", 35.6580, 139.7016),
            new HubPreset("ginza", "도쿄", "긴자역", "긴자, 유라쿠초", 35.6712, 139.7650),
            new HubPreset("tokyo_station", "도쿄", "도쿄역", "마루노우치, 야에스", 35.6812, 139.7671),
            new HubPreset("asakusa", "도쿄", "아사쿠사", "카미나리몬, 센소지", 35.7111, 139.7964),
            new HubPreset("akihabara", "도쿄", "아키하바라역", "전기거리, 칸다", 35.6984, 139.7731),
            new HubPreset("tenjin", "후쿠오카", "텐진역", "지하상가, 이와타야", 33.5913, 130.3986),
            new HubPreset("daimyo", "후쿠오카", "다이묘", "니시도리, 아카사카", 33.5881, 130.3938),
            new HubPreset("imaizumi", "후쿠오카", "이마이즈미", "케고, 국체도로", 33.5849, 130.3984),
            new HubPreset("yakuin", "후쿠오카", "야쿠인역", "와타나베도리, 시로가네", 33.5824, 130.4017),
            new HubPreset("nakasu", "후쿠오카", "나카스", "포장마차 거리, 카와바타", 33.5935, 130.4056),
            new HubPreset("hakata_station", "후쿠오카", "하카타역", "하카타구치, 치쿠시구치", 33.5900, 130.4207)
    );
}
