package com.lasttrainhome.planning;

import com.lasttrainhome.transit.Station;
import java.util.List;

/** A possible meeting, from the last arrival until the first person has to leave. */
public record Meeting(Station station, int start, int end, List<Itinerary> itineraries) {

    public Meeting {
        itineraries = List.copyOf(itineraries);
    }

    public int durationSeconds() {
        return end - start;
    }
}
