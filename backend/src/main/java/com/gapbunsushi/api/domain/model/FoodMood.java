package com.gapbunsushi.api.domain.model;

import java.util.Arrays;
import java.util.List;

public enum FoodMood {
    ALL("all", "전체", "", List.of(
            "restaurant", "ramen_restaurant", "sushi_restaurant",
            "japanese_restaurant", "barbecue_restaurant", "seafood_restaurant"
    )),
    RAMEN("ramen", "라멘/면", "ラーメン つけ麺 うどん そば", List.of("ramen_restaurant")),
    SUSHI("sushi", "스시/해산물", "寿司 海鮮丼 刺身", List.of("sushi_restaurant", "seafood_restaurant")),
    TONKATSU("tonkatsu", "돈카츠/튀김", "とんかつ 天ぷら 串カツ", List.of("japanese_restaurant")),
    YAKINIKU("yakiniku", "야키니쿠/육류", "焼肉 ステーキ 鉄板焼き すき焼き", List.of("barbecue_restaurant", "steak_house")),
    DONBURI("donburi", "덮밥/정식", "定食 丼 カレー 洋食", List.of("japanese_restaurant")),
    IZAKAYA("izakaya", "이자카야", "居酒屋 焼き鳥 もつ焼き", List.of("japanese_restaurant", "bar")),
    OTHER("other", "일식/기타", "", List.of("restaurant"));

    private final String id;
    private final String labelKo;
    private final String textQueryJa;
    private final List<String> includedTypes;

    FoodMood(String id, String labelKo, String textQueryJa, List<String> includedTypes) {
        this.id = id;
        this.labelKo = labelKo;
        this.textQueryJa = textQueryJa;
        this.includedTypes = includedTypes;
    }

    public String getId() {
        return id;
    }

    public String getLabelKo() {
        return labelKo;
    }

    public String getTextQueryJa() {
        return textQueryJa;
    }

    public List<String> getIncludedTypes() {
        return includedTypes;
    }

    public static FoodMood fromQueryParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return ALL;
        }
        return Arrays.stream(values())
                .filter(m -> m != OTHER && m.id.equalsIgnoreCase(raw.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported mood: " + raw));
    }

    public static FoodMood classifyFromPlace(FoodMood requestedMood, String primaryType, List<String> types, String displayName) {
        String name = displayName == null ? "" : displayName.toLowerCase();
        List<String> allTypes = types == null ? List.of() : types;
        String primary = primaryType == null ? "" : primaryType;

        // 보조 타입은 넉넉하게 붙어 온다 (스시로에 ramen_restaurant, 골든가이에 ramen_restaurant).
        // 그래서 대표 타입 -> 이름 -> 검색한 카테고리 -> 보조 타입 순으로 본다.
        FoodMood byPrimary = fromPlaceType(primary);
        if (byPrimary != null) {
            return byPrimary;
        }
        FoodMood byName = fromName(name);
        if (byName != null) {
            return byName;
        }
        if (requestedMood != null && requestedMood != ALL && requestedMood != OTHER) {
            return requestedMood;
        }
        for (String type : allTypes) {
            FoodMood bySecondary = fromPlaceType(type);
            if (bySecondary != null) {
                return bySecondary;
            }
        }
        return OTHER;
    }

    private static FoodMood fromPlaceType(String type) {
        return switch (type) {
            case "ramen_restaurant" -> RAMEN;
            case "sushi_restaurant", "seafood_restaurant" -> SUSHI;
            case "barbecue_restaurant", "steak_house" -> YAKINIKU;
            default -> null;
        };
    }

    private static FoodMood fromName(String name) {
        if (containsAny(name, "らーめん", "ラーメン", "ramen", "つけ麺", "うどん", "そば", "라멘", "우동", "소바")) {
            return RAMEN;
        }
        if (containsAny(name, "寿司", "すし", "鮨", "海鮮", "sushi", "스시", "초밥")) {
            return SUSHI;
        }
        if (containsAny(name, "とんかつ", "豚カツ", "天ぷら", "串カツ", "tonkatsu", "tempura", "돈카츠", "돈까스", "텐동", "덴푸라")) {
            return TONKATSU;
        }
        if (containsAny(name, "焼肉", "ステーキ", "牛たん", "すき焼き", "yakiniku", "야키니쿠", "규카츠")) {
            return YAKINIKU;
        }
        if (containsAny(name, "居酒屋", "焼き鳥", "焼鳥", "もつ焼", "izakaya", "yakitori", "이자카야", "야키토리")) {
            return IZAKAYA;
        }
        if (containsAny(name, "定食", "丼", "カレー", "牛丼", "洋食", "덮밥", "카레", "정식")) {
            return DONBURI;
        }
        return null;
    }

    private static boolean containsAny(String target, String... tokens) {
        for (String token : tokens) {
            if (target.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
