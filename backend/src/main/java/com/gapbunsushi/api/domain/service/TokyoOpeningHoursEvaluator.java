package com.gapbunsushi.api.domain.service;

import com.gapbunsushi.api.domain.model.OpeningPeriod;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class TokyoOpeningHoursEvaluator {

    public static final ZoneId TOKYO_ZONE = ZoneId.of("Asia/Tokyo");
    public static final int CLOSING_SOON_THRESHOLD_MINUTES = 40;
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
                ZonedDateTime closesAt = tokyoNow
                        .withSecond(0)
                        .withNano(0)
                        .plusMinutes(remainingMinutes);
                boolean closingSoon = remainingMinutes <= CLOSING_SOON_THRESHOLD_MINUTES;
                String label = closesAt.format(HH_MM) + " 마감";
                return new OpeningEvaluation(
                        true,
                        closingSoon,
                        closesAt.toInstant().toString(),
                        label
                );
            }
        }

        return OpeningEvaluation.closed();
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
