package com.lasttrainhome.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** Turns the planner's times into exact moments. */
final class LocalTimes {

    static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private LocalTimes() {
    }

    /** Seconds count from midnight on the travel date, so 90600 is 01:10 the next morning. */
    static OffsetDateTime at(LocalDate travelDate, int seconds) {
        return travelDate.atStartOfDay(ZONE).plusSeconds(seconds).toOffsetDateTime();
    }
}
