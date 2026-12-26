package com.lasttrainhome.transit;

import java.time.LocalDate;
import java.util.List;

/**
 * A trip on one particular service date.
 *
 * <p>Its times count from midnight at the start of the travel date, not the service date. That
 * puts yesterday's late trains, today's trains and tomorrow's early trains on one timeline.
 */
public record TrainRun(String tripId, LocalDate serviceDate, List<StopTime> stopTimes) {

    public TrainRun {
        stopTimes = List.copyOf(stopTimes);
    }
}
