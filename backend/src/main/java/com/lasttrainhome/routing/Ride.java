package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import java.time.LocalDate;
import java.util.List;

/**
 * Time spent on one train, with every stop from boarding to getting off. Times count from midnight
 * on the travel date. The service date identifies the train, and may be the day before.
 */
public record Ride(String tripId, LocalDate serviceDate, List<StopTime> stops) {

    public Ride {
        stops = List.copyOf(stops);
    }

    public StopTime boarding() {
        return stops.getFirst();
    }

    public StopTime alighting() {
        return stops.getLast();
    }

    public List<StopTime> intermediateStops() {
        return stops.subList(1, stops.size() - 1);
    }
}
