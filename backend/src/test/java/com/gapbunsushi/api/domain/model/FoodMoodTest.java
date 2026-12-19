package com.gapbunsushi.api.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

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
}
