package com.gapbunsushi.api.domain.service;

import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class TokyoOpeningHoursEvaluator {

    public static final ZoneId TOKYO_ZONE = ZoneId.of("Asia/Tokyo");
    public static final int CLOSING_SOON_THRESHOLD_MINUTES = 40;
    // Google currentOpeningHours 는 요청일 0시부터 7일치를 준다
    public static final int CURRENT_HOURS_WINDOW_DAYS = 7;
    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final int MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record OpeningEvaluation(
            boolean isOpenNow,
            boolean isClosingSoon,
            String closesAtIso,
            String closesAtLabel
    ) {
        public static OpeningEvaluation closed() {
            return new OpeningEvaluation(false, false, null, null);
        }
    }

    public OpeningEvaluation evaluate(List<OpeningPeriod> periods, Boolean fallbackOpenNow, Instant nowInstant) {
        if (periods == null || periods.isEmpty()) {
            if (Boolean.TRUE.equals(fallbackOpenNow)) {
                return new OpeningEvaluation(true, false, null, "영업 중");
            }
            return OpeningEvaluation.closed();
        }

        ZonedDateTime tokyoNow = nowInstant.atZone(TOKYO_ZONE);
        int nowWeekMinute = toGoogleWeekMinute(tokyoNow.getDayOfWeek(), tokyoNow.getHour(), tokyoNow.getMinute());

        for (OpeningPeriod period : periods) {
            if (period.isTwentyFourSeven() || period.closeDay() == null
                    || period.closeHour() == null || period.closeMinute() == null) {
                return new OpeningEvaluation(true, false, null, "24시간 영업");
            }

            int start = period.openDay() * MINUTES_PER_DAY + period.openHour() * 60 + period.openMinute();
            int end = period.closeDay() * MINUTES_PER_DAY + period.closeHour() * 60 + period.closeMinute();

            if (start == end) {
                return new OpeningEvaluation(true, false, null, "24시간 영업");
            }

            int remainingMinutes = computeRemainingMinutesIfInside(nowWeekMinute, start, end);
            if (remainingMinutes > 0) {
                return openFor(remainingMinutes, tokyoNow);
            }
        }

        return OpeningEvaluation.closed();
    }

    /**
     * 임시 휴무와 특별 영업시간이 반영된 날짜별 구간으로 판별한다.
     * 주간 영업 구간은 7일 범위 끝에서 잘린 구간의 마감 시각을 채울 때만 쓴다.
     */
    public OpeningEvaluation evaluateDated(
            List<DatedOpeningPeriod> datedPeriods,
            List<OpeningPeriod> weeklyPeriods,
            Instant nowInstant
    ) {
        ZonedDateTime tokyoNow = nowInstant.atZone(TOKYO_ZONE);
        LocalDateTime now = tokyoNow.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES);

        for (DatedOpeningPeriod period : datedPeriods) {
            if (now.isBefore(period.opensAt())) {
                continue;
            }
            if (period.closesAt() == null) {
                return openPastWindowEnd(weeklyPeriods, nowInstant);
            }
            if (now.isBefore(period.closesAt())) {
                return openFor(ChronoUnit.MINUTES.between(now, period.closesAt()), tokyoNow);
            }
        }

        return OpeningEvaluation.closed();
    }

    /** fetchedAt 에 받은 currentOpeningHours 의 7일 범위가 끝나는 시각. */
    public Instant currentHoursValidUntil(Instant fetchedAt) {
        return startOfTokyoDay(fetchedAt, CURRENT_HOURS_WINDOW_DAYS);
    }

    private OpeningEvaluation openPastWindowEnd(List<OpeningPeriod> weeklyPeriods, Instant nowInstant) {
        OpeningEvaluation weekly = evaluate(weeklyPeriods, false, nowInstant);
        // 오늘을 넘겨 영업하는 구간이므로 오늘 안에 끝나는 주간 마감 시각은 특별 영업시간과 맞지 않는다
        boolean weeklyCloseFits = weekly.closesAtIso() == null
                || !Instant.parse(weekly.closesAtIso()).isBefore(startOfTokyoDay(nowInstant, 1));
        return weekly.isOpenNow() && weeklyCloseFits
                ? weekly
                : new OpeningEvaluation(true, false, null, null);
    }

    private OpeningEvaluation openFor(long remainingMinutes, ZonedDateTime tokyoNow) {
        ZonedDateTime closesAt = tokyoNow.truncatedTo(ChronoUnit.MINUTES).plusMinutes(remainingMinutes);
        return new OpeningEvaluation(
                true,
                remainingMinutes <= CLOSING_SOON_THRESHOLD_MINUTES,
                closesAt.toInstant().toString(),
                closesAt.format(HH_MM) + " 마감"
        );
    }

    private Instant startOfTokyoDay(Instant instant, int daysLater) {
        return instant.atZone(TOKYO_ZONE).toLocalDate().plusDays(daysLater).atStartOfDay(TOKYO_ZONE).toInstant();
    }

    private int computeRemainingMinutesIfInside(int now, int start, int end) {
        if (start < end) {
            if (now >= start && now < end) {
                return end - now;
            }
            return -1;
        }
        // Wraps across Saturday night -> Sunday morning (week boundary)
        if (now >= start) {
            return (MINUTES_PER_WEEK - now) + end;
        }
        if (now < end) {
            return end - now;
        }
        return -1;
    }

    private int toGoogleWeekMinute(DayOfWeek dayOfWeek, int hour, int minute) {
        int googleDay = dayOfWeek == DayOfWeek.SUNDAY ? 0 : dayOfWeek.getValue();
        return googleDay * MINUTES_PER_DAY + hour * 60 + minute;
    }
}
