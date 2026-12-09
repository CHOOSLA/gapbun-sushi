package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.gapbunsushi.api.domain.model.OpeningPeriod;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class TokyoOpeningHoursEvaluatorTest {

    private final TokyoOpeningHoursEvaluator evaluator = new TokyoOpeningHoursEvaluator();

    @Test
    void excludesRestaurantDuringAfternoonBreakTime() {
        // Tuesday (2): Lunch 11:00-15:00, Dinner 17:30-22:00
        List<OpeningPeriod> splitShift = List.of(
                new OpeningPeriod(2, 11, 0, 2, 15, 0),
                new OpeningPeriod(2, 17, 30, 2, 22, 0)
        );
        // 2026-12-08 is Tuesday in Asia/Tokyo. Check 16:00 JST (break time)
        Instant breakTime = ZonedDateTime.of(2026, 12, 8, 16, 0, 0, 0, TokyoOpeningHoursEvaluator.TOKYO_ZONE)
                .toInstant();

        var result = evaluator.evaluate(splitShift, true, breakTime);
        assertThat(result.isOpenNow()).isFalse();
    }

    @Test
    void marksClosingSoonWhenFortyMinutesOrLessRemain() {
        List<OpeningPeriod> dinner = List.of(
                new OpeningPeriod(2, 17, 30, 2, 22, 0)
        );
        // Tuesday 21:25 JST -> 35 mins left (<= 40m)
        Instant thirtyFiveMinsLeft = ZonedDateTime.of(2026, 12, 8, 21, 25, 0, 0, TokyoOpeningHoursEvaluator.TOKYO_ZONE)
                .toInstant();

        var result = evaluator.evaluate(dinner, false, thirtyFiveMinsLeft);
        assertThat(result.isOpenNow()).isTrue();
        assertThat(result.isClosingSoon()).isTrue();
        assertThat(result.closesAtLabel()).isEqualTo("22:00 마감");
    }

    @Test
    void supportsOvernightAndSaturdayToSundayWeekWrap() {
        // Saturday (6) 18:00 -> Sunday (0) 02:00
        List<OpeningPeriod> lateIzakaya = List.of(
                new OpeningPeriod(6, 18, 0, 0, 2, 0)
        );
        // Sunday 2026-12-13 01:30 JST -> 30 mins before 02:00 close
        Instant sundayEarlyMorning = ZonedDateTime.of(2026, 12, 13, 1, 30, 0, 0, TokyoOpeningHoursEvaluator.TOKYO_ZONE)
                .toInstant();

        var result = evaluator.evaluate(lateIzakaya, false, sundayEarlyMorning);
        assertThat(result.isOpenNow()).isTrue();
        assertThat(result.isClosingSoon()).isTrue();
        assertThat(result.closesAtLabel()).isEqualTo("02:00 마감");
    }
}
