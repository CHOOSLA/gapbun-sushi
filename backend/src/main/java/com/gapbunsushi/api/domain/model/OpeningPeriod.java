package com.gapbunsushi.api.domain.model;

/**
 * Weekly opening period in Asia/Tokyo local time.
 * Day convention matches Google Places API: 0 = Sunday, 1 = Monday, ..., 6 = Saturday.
 * If closeDay is null (24-hour open), openDay=0, openHour=0, openMinute=0, closeDay=null indicates 24/7.
 */
public record OpeningPeriod(
        int openDay,
        int openHour,
        int openMinute,
        Integer closeDay,
        Integer closeHour,
        Integer closeMinute
) {
    public boolean isTwentyFourSeven() {
        return closeDay == null && openDay == 0 && openHour == 0 && openMinute == 0;
    }
}
