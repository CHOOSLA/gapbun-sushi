package com.gapbunsushi.api.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FoodMoodTest {

    @Test
    void primaryTypeAndNameOutrankTheSearchedMood() {
        assertThat(FoodMood.classifyFromPlace(FoodMood.DONBURI, "ramen_restaurant", List.of(), "멘야"))
                .isEqualTo(FoodMood.RAMEN);
        assertThat(FoodMood.classifyFromPlace(FoodMood.DONBURI, "japanese_restaurant", List.of(), "とんかつ 檍"))
                .isEqualTo(FoodMood.TONKATSU);
    }

    @Test
    void searchedMoodOutranksSecondaryTypes() {
        assertThat(FoodMood.classifyFromPlace(
                FoodMood.IZAKAYA, "japanese_restaurant", List.of("ramen_restaurant"), "토리타케"
        )).isEqualTo(FoodMood.IZAKAYA);
    }

    @Test
    void searchWithoutMoodFallsBackToSecondaryTypesThenOther() {
        assertThat(FoodMood.classifyFromPlace(
                FoodMood.ALL, "japanese_restaurant", List.of("sushi_restaurant"), "하나"
        )).isEqualTo(FoodMood.SUSHI);
        assertThat(FoodMood.classifyFromPlace(FoodMood.ALL, "japanese_restaurant", List.of(), "하나"))
                .isEqualTo(FoodMood.OTHER);
    }

    @ParameterizedTest
    @CsvSource({
            "hot_pot_restaurant, HOTPOT", "japanese_curry_restaurant, WESTERN", "hamburger_restaurant, WESTERN",
            "bistro, WESTERN", "chinese_restaurant, ASIAN", "korean_restaurant, ASIAN", "kebab_shop, ASIAN",
            "noodle_shop, RAMEN", "tonkatsu_restaurant, TONKATSU", "yakiniku_restaurant, YAKINIKU",
            "yakitori_restaurant, IZAKAYA", "coffee_shop, CAFE", "food_court, OTHER"
    })
    void primaryTypeDecidesTheMood(String primaryType, FoodMood expected) {
        assertThat(FoodMood.classifyFromPlace(FoodMood.ALL, primaryType, List.of(), "하나")).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "もつ鍋 田しゅう, HOTPOT", "하카타 미즈타키 나가노, HOTPOT", "鉄なべ餃子, ASIAN", "키친 카레, WESTERN",
            "もつ焼き 山田, IZAKAYA", "すき焼き 今半, YAKINIKU", "中華そば 青葉, RAMEN", "カレー丼 一番, DONBURI",
            "しゃぶしゃぶ すき焼きしゃぶ禅 花柚香, HOTPOT", "샤부샤부 스키야키 샤부젠, HOTPOT",
            "Hakata Shabu Shabu IRODORI, HOTPOT", "Mizutaki Hakataro, HOTPOT", "焼肉 もつ鍋 大黒, YAKINIKU",
            "원조 하카타 멘타이쥬, DONBURI"
    })
    void nameDecidesTheMoodWhenThePrimaryTypeIsGeneric(String name, FoodMood expected) {
        assertThat(FoodMood.classifyFromPlace(FoodMood.ALL, "japanese_restaurant", List.of(), name)).isEqualTo(expected);
    }

    @Test
    void readsTheNextNameOnlyWhenTheFirstOneHasNoClue() {
        assertThat(classifyGeneric("Samonji", "博多水炊き さもんじ")).isEqualTo(FoodMood.HOTPOT);
        assertThat(classifyGeneric("하카타 라멘 하나", "もつ鍋 はな")).isEqualTo(FoodMood.RAMEN);
        assertThat(classifyGeneric("하나", null)).isEqualTo(FoodMood.OTHER);
    }

    @Test
    void secondaryCafeTypeDoesNotTurnAMealPlaceIntoACafe() {
        assertThat(FoodMood.classifyFromPlace(
                FoodMood.ALL, "restaurant", List.of("cafe", "bakery", "italian_restaurant"), "하나"
        )).isEqualTo(FoodMood.WESTERN);
        assertThat(FoodMood.classifyFromPlace(FoodMood.ALL, "restaurant", List.of("cafe"), "하나"))
                .isEqualTo(FoodMood.OTHER);
    }

    @Test
    void acceptsAPlaceUnlessItsPrimaryTypeIsAnotherDish() {
        assertThat(FoodMood.RAMEN.accepts("ramen_restaurant")).isTrue();
        assertThat(FoodMood.RAMEN.accepts("sushi_restaurant")).isFalse();
        assertThat(FoodMood.SUSHI.accepts("ramen_restaurant")).isFalse();
        assertThat(FoodMood.YAKINIKU.accepts("tonkatsu_restaurant")).isFalse();

        // 여러 음식을 파는 곳은 Google 검색 결과를 믿는다
        assertThat(FoodMood.RAMEN.accepts("chinese_restaurant")).isTrue();
        assertThat(FoodMood.TONKATSU.accepts("japanese_izakaya_restaurant")).isTrue();
        assertThat(FoodMood.HOTPOT.accepts("yakiniku_restaurant")).isTrue();
        assertThat(FoodMood.DONBURI.accepts("tonkatsu_restaurant")).isTrue();
        assertThat(FoodMood.RAMEN.accepts(null)).isTrue();
    }

    @Test
    void everyPlaceTypeBelongsToOneMoodAndFitsOneRequest() {
        List<String> classifyingTypes = Arrays.stream(FoodMood.values())
                .filter(mood -> mood != FoodMood.ALL)
                .flatMap(mood -> mood.getPlaceTypes().stream())
                .toList();

        assertThat(classifyingTypes).doesNotHaveDuplicates();
        assertThat(FoodMood.values()).allSatisfy(mood -> assertThat(mood.getPlaceTypes()).hasSizeLessThanOrEqualTo(50));
    }

    private static FoodMood classifyGeneric(String displayName, String japaneseName) {
        return FoodMood.classifyFromPlace(
                FoodMood.ALL, "japanese_restaurant", List.of(), displayName, japaneseName
        );
    }
}
