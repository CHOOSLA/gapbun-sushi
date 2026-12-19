package com.gapbunsushi.api.domain.model;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * textQueryJa 가 있으면 그 문구로, 없으면 placeTypes 로 Google 을 검색한다.
 * placeTypes 는 식당의 대표 타입으로 카테고리를 정할 때도 쓴다.
 */
public enum FoodMood {
    // 음식점에는 대개 restaurant 가 붙지만, 세부 타입만 붙은 곳도 빠지지 않게 흔한 타입을 함께 적는다 (요청당 최대 50개)
    ALL("all", "전체", null, List.of(
            "restaurant", "japanese_restaurant", "ramen_restaurant", "noodle_shop", "sushi_restaurant",
            "seafood_restaurant", "tonkatsu_restaurant", "yakiniku_restaurant", "barbecue_restaurant",
            "korean_barbecue_restaurant", "steak_house", "japanese_izakaya_restaurant", "yakitori_restaurant",
            "hot_pot_restaurant", "japanese_curry_restaurant", "western_restaurant", "family_restaurant",
            "italian_restaurant", "pizza_restaurant", "french_restaurant", "spanish_restaurant",
            "american_restaurant", "hamburger_restaurant", "mexican_restaurant", "brunch_restaurant",
            "chinese_restaurant", "taiwanese_restaurant", "korean_restaurant", "asian_restaurant",
            "thai_restaurant", "vietnamese_restaurant", "indian_restaurant", "fast_food_restaurant",
            "buffet_restaurant", "food_court", "cafeteria", "diner", "bistro", "deli", "sandwich_shop",
            "salad_shop", "kebab_shop", "bar_and_grill", "gastropub", "meal_takeaway"
    )),
    RAMEN("ramen", "라멘/면", "ラーメン つけ麺 うどん そば", List.of(
            "ramen_restaurant", "noodle_shop", "chinese_noodle_restaurant"
    )),
    SUSHI("sushi", "스시/해산물", "寿司 海鮮丼 刺身", List.of(
            "sushi_restaurant", "seafood_restaurant", "oyster_bar_restaurant"
    )),
    TONKATSU("tonkatsu", "돈카츠/튀김", "とんかつ 天ぷら 串カツ", List.of("tonkatsu_restaurant")),
    YAKINIKU("yakiniku", "야키니쿠/육류", "焼肉 ステーキ 鉄板焼き すき焼き", List.of(
            "yakiniku_restaurant", "barbecue_restaurant", "korean_barbecue_restaurant",
            "mongolian_barbecue_restaurant", "steak_house"
    )),
    DONBURI("donburi", "덮밥/정식", "定食 丼 カレー 洋食", List.of()),
    IZAKAYA("izakaya", "이자카야", "居酒屋 焼き鳥 もつ焼き", List.of(
            "japanese_izakaya_restaurant", "yakitori_restaurant"
    )),
    HOTPOT("hotpot", "전골/나베", "もつ鍋 水炊き しゃぶしゃぶ すき焼き", List.of("hot_pot_restaurant")),
    WESTERN("western", "카레/양식", null, List.of(
            "western_restaurant", "japanese_curry_restaurant", "family_restaurant",
            "italian_restaurant", "pizza_restaurant", "french_restaurant", "spanish_restaurant",
            "tapas_restaurant", "mediterranean_restaurant", "european_restaurant", "german_restaurant",
            "british_restaurant", "portuguese_restaurant", "greek_restaurant", "russian_restaurant",
            "american_restaurant", "hamburger_restaurant", "hot_dog_restaurant", "hawaiian_restaurant",
            "mexican_restaurant", "taco_restaurant", "tex_mex_restaurant", "latin_american_restaurant",
            "brazilian_restaurant", "peruvian_restaurant", "breakfast_restaurant", "brunch_restaurant",
            "soup_restaurant", "fondue_restaurant", "bistro", "diner", "deli", "sandwich_shop", "salad_shop"
    )),
    ASIAN("asian", "중식/아시아", null, List.of(
            "chinese_restaurant", "cantonese_restaurant", "dim_sum_restaurant", "dumpling_restaurant",
            "taiwanese_restaurant", "korean_restaurant", "asian_restaurant", "asian_fusion_restaurant",
            "thai_restaurant", "vietnamese_restaurant", "indonesian_restaurant", "malaysian_restaurant",
            "filipino_restaurant", "cambodian_restaurant", "burmese_restaurant", "indian_restaurant",
            "north_indian_restaurant", "south_indian_restaurant", "pakistani_restaurant",
            "bangladeshi_restaurant", "sri_lankan_restaurant", "tibetan_restaurant", "turkish_restaurant",
            "middle_eastern_restaurant", "lebanese_restaurant", "persian_restaurant", "halal_restaurant",
            "kebab_shop"
    )),
    CAFE("cafe", "카페/디저트", null, List.of(
            "cafe", "coffee_shop", "coffee_stand", "coffee_roastery", "tea_house", "juice_shop",
            "bakery", "bagel_shop", "cake_shop", "pastry_shop", "confectionery", "chocolate_shop",
            "dessert_shop", "dessert_restaurant", "ice_cream_shop", "donut_shop", "acai_shop"
    )),
    OTHER("other", "일식/기타", null, List.of());

    /** 파는 음식 하나로 갈리는 카테고리. */
    private static final Set<FoodMood> SINGLE_DISH_MOODS = EnumSet.of(RAMEN, SUSHI, TONKATSU, YAKINIKU);

    private final String id;
    private final String labelKo;
    private final String textQueryJa;
    private final List<String> placeTypes;

    FoodMood(String id, String labelKo, String textQueryJa, List<String> placeTypes) {
        this.id = id;
        this.labelKo = labelKo;
        this.textQueryJa = textQueryJa;
        this.placeTypes = placeTypes;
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

    public List<String> getPlaceTypes() {
        return placeTypes;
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

    /**
     * 이 카테고리 검색에 나온 식당을 이 카테고리 덱에 넣을지 대표 타입으로 정한다.
     * 라멘도 파는 회전초밥집이 라멘 검색에 나와도 라멘 덱에는 넣지 않는다.
     */
    public boolean accepts(String primaryType) {
        FoodMood byPrimary = fromPlaceType(primaryType == null ? "" : primaryType);
        return byPrimary == null || byPrimary == this
                || !SINGLE_DISH_MOODS.contains(this) || !SINGLE_DISH_MOODS.contains(byPrimary);
    }

    /** names 는 먼저 믿을 이름부터 적는다. 앞 이름에 단서가 없을 때만 다음 이름을 본다. */
    public static FoodMood classifyFromPlace(
            FoodMood requestedMood, String primaryType, List<String> types, String... names
    ) {
        List<String> allTypes = types == null ? List.of() : types;
        String primary = primaryType == null ? "" : primaryType;

        // 보조 타입은 넉넉하게 붙어 온다 (스시로에 ramen_restaurant, 골든가이에 ramen_restaurant).
        // 그래서 대표 타입 -> 이름 -> 검색한 카테고리 -> 보조 타입 순으로 본다.
        FoodMood byPrimary = fromPlaceType(primary);
        if (byPrimary != null) {
            return byPrimary;
        }
        for (String name : names) {
            FoodMood byName = fromName(name);
            if (byName != null) {
                return byName;
            }
        }
        if (requestedMood != null && requestedMood != ALL && requestedMood != OTHER) {
            return requestedMood;
        }
        for (String type : allTypes) {
            FoodMood bySecondary = fromPlaceType(type);
            // 식사를 파는 곳에도 cafe 나 bakery 가 보조 타입으로 붙으므로 카페는 대표 타입으로만 정한다
            if (bySecondary != null && bySecondary != CAFE) {
                return bySecondary;
            }
        }
        return OTHER;
    }

    private static FoodMood fromPlaceType(String type) {
        for (FoodMood mood : values()) {
            if (mood != ALL && mood.placeTypes.contains(type)) {
                return mood;
            }
        }
        return null;
    }

    private static FoodMood fromName(String rawName) {
        if (rawName == null) {
            return null;
        }
        String name = rawName.toLowerCase();
        if (containsAny(name, "らーめん", "ラーメン", "ramen", "つけ麺", "うどん", "そば", "라멘", "우동", "소바")) {
            return RAMEN;
        }
        if (containsAny(name, "寿司", "すし", "鮨", "海鮮", "sushi", "스시", "초밥")) {
            return SUSHI;
        }
        if (containsAny(name, "とんかつ", "豚カツ", "天ぷら", "串カツ", "tonkatsu", "tempura", "돈카츠", "돈까스", "텐동", "덴푸라")) {
            return TONKATSU;
        }
        if (containsAny(name, "焼肉", "ステーキ", "牛たん", "yakiniku", "야키니쿠", "규카츠")) {
            return YAKINIKU;
        }
        if (containsAny(name, "もつ鍋", "水炊き", "水たき", "しゃぶしゃぶ", "ちゃんこ", "motsunabe", "mizutaki", "shabu",
                "모츠나베", "미즈타키", "샤브샤브", "샤부샤부")) {
            return HOTPOT;
        }
        // 샤부샤부집은 이름에 すき焼き 를 함께 적는 곳이 많아 전골 낱말보다 나중에 본다
        if (name.contains("すき焼き")) {
            return YAKINIKU;
        }
        if (containsAny(name, "居酒屋", "焼き鳥", "焼鳥", "もつ焼", "izakaya", "yakitori", "이자카야", "야키토리")) {
            return IZAKAYA;
        }
        if (containsAny(name, "定食", "丼", "牛丼", "うな重", "めんたい重", "덮밥", "정식", "멘타이쥬")) {
            return DONBURI;
        }
        if (containsAny(name, "中華", "中国料理", "餃子", "韓国料理", "タイ料理", "インド料理", "중화", "중국", "교자", "만두")) {
            return ASIAN;
        }
        if (containsAny(name, "カレー", "洋食", "ハンバーグ", "バーガー", "ピザ", "パスタ", "카레", "함바그", "버거", "피자", "파스타")) {
            return WESTERN;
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
