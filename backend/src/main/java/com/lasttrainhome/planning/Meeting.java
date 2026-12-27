package com.lasttrainhome.planning;

import com.lasttrainhome.transit.Station;
import java.util.List;
import java.util.function.Predicate;

/**
 * A possible meeting, from the last arrival until the first person has to leave. When even the
 * closest option does not work, the end can be before the start.
 */
public record Meeting(Station station, int start, int end, List<Itinerary> itineraries) {

    public Meeting {
        itineraries = List.copyOf(itineraries);
    }

    public int durationSeconds() {
        return end - start;
    }

    /** The people whose arrival decides when the meeting can start. */
    public List<String> startSetBy() {
        return names(itinerary -> itinerary.outbound().arrival() == start);
    }

    /** The people whose train home decides when the meeting has to end. */
    public List<String> endSetBy() {
        return names(itinerary -> itinerary.homeward().departure() == end);
    }

    /** The largest share of anyone's time window that is used up by travelling and waiting. */
    public int longestReservedSeconds() {
        return itineraries.stream().mapToInt(Itinerary::reservedSeconds).max().orElseThrow();
    }

    public int totalChanges() {
        return itineraries.stream().mapToInt(Itinerary::changes).sum();
    }

    private List<String> names(Predicate<Itinerary> condition) {
        return itineraries.stream().filter(condition).map(itinerary -> itinerary.participant().name()).toList();
    }
}
