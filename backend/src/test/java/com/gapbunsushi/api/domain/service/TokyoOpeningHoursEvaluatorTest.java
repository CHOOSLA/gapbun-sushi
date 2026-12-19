package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import java.time.Instant;
import java.time.LocalDateTime;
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

    @Test
    void treatsTemporaryClosureAsClosedEvenWhenWeeklyScheduleIsOpen() {
        // 평소 토요일 11:00-22:00 영업이지만 12월 19일 토요일은 임시 휴무
        List<OpeningPeriod> weekly = List.of(new OpeningPeriod(6, 11, 0, 6, 22, 0));
        List<DatedOpeningPeriod> dated = List.of(period("2026-12-20T11:00", "2026-12-20T22:00"));

        assertThat(evaluator.evaluate(weekly, true, tokyo("2026-12-19T12:00")).isOpenNow()).isTrue();
        assertThat(evaluator.evaluateDated(dated, weekly, tokyo("2026-12-19T12:00")).isOpenNow()).isFalse();
        assertThat(evaluator.evaluateDated(List.of(), weekly, tokyo("2026-12-19T12:00")).isOpenNow()).isFalse();
    }

    @Test
    void followsSpecialHoursInsteadOfWeeklyClosingTime() {
        List<OpeningPeriod> weekly = List.of(new OpeningPeriod(6, 11, 0, 6, 22, 0));
        List<DatedOpeningPeriod> shortened = List.of(period("2026-12-19T11:00", "2026-12-19T15:00"));

        var beforeClose = evaluator.evaluateDated(shortened, weekly, tokyo("2026-12-19T14:20"));
        assertThat(beforeClose.isOpenNow()).isTrue();
        assertThat(beforeClose.isClosingSoon()).isTrue();
        assertThat(beforeClose.closesAtLabel()).isEqualTo("15:00 마감");
        assertThat(beforeClose.closesAtIso()).isEqualTo("2026-12-19T06:00:00Z");

        assertThat(evaluator.evaluateDated(shortened, weekly, tokyo("2026-12-19T15:00")).isOpenNow()).isFalse();
    }

    @Test
    void takesClosingTimeFromWeeklyScheduleWhenPeriodRunsPastTheWindow() {
        List<DatedOpeningPeriod> runsPastWindow = List.of(period("2026-12-25T18:00", null));
        List<OpeningPeriod> closesAtTwo = List.of(new OpeningPeriod(5, 18, 0, 6, 2, 0));

        var result = evaluator.evaluateDated(runsPastWindow, closesAtTwo, tokyo("2026-12-25T23:30"));
        assertThat(result.isOpenNow()).isTrue();
        assertThat(result.isClosingSoon()).isFalse();
        assertThat(result.closesAtLabel()).isEqualTo("02:00 마감");
    }

    @Test
    void omitsWeeklyClosingTimeThatContradictsAPeriodRunningPastTheWindow() {
        // 섣달그믐에 자정을 넘겨 영업하는 소바집. 평소 마감 21:00 을 보여 주면 안 된다.
        List<DatedOpeningPeriod> allNight = List.of(period("2026-12-31T11:00", null));
        List<OpeningPeriod> closesAtNine = List.of(new OpeningPeriod(4, 11, 0, 4, 21, 0));

        for (String time : List.of("2026-12-31T20:30", "2026-12-31T22:00")) {
            var result = evaluator.evaluateDated(allNight, closesAtNine, tokyo(time));
            assertThat(result.isOpenNow()).isTrue();
            assertThat(result.isClosingSoon()).isFalse();
            assertThat(result.closesAtLabel()).isNull();
        }
    }

    @Test
    void currentHoursExpireAtTokyoMidnightAfterSevenDays() {
        assertThat(evaluator.currentHoursValidUntil(tokyo("2026-12-19T00:00"))).isEqualTo(tokyo("2026-12-26T00:00"));
        assertThat(evaluator.currentHoursValidUntil(tokyo("2026-12-19T23:59"))).isEqualTo(tokyo("2026-12-26T00:00"));
    }

    private static DatedOpeningPeriod period(String opensAt, String closesAt) {
        return new DatedOpeningPeriod(
                LocalDateTime.parse(opensAt), closesAt == null ? null : LocalDateTime.parse(closesAt)
        );
    }

    private static Instant tokyo(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(TokyoOpeningHoursEvaluator.TOKYO_ZONE).toInstant();
    }
}
