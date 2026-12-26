package com.lasttrainhome.routing;

import java.time.LocalDate;

/**
 * Time spent on one train, from boarding to getting off. Times count from midnight on the travel
 * date. The service date identifies the train, and may be the day before the travel date.
 */
public record Ride(String tripId, LocalDate serviceDate, String fromStationId, int departure,
        String toStationId, int arrival) {
}
