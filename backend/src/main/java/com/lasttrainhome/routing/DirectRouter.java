package com.lasttrainhome.routing;

import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the best journeys that use a single train.
 *
 * <p>Each search reads the timetable once and answers for every station together.
 * Stations that cannot be reached are absent from the result.
 */
public final class DirectRouter {

    private final Timetable timetable;

    public DirectRouter(Timetable timetable) {
        this.timetable = timetable;
    }

    /** For each station, the journey from the origin that arrives earliest. */
    public Map<String, Journey> earliestArrivals(String originId, int availableFrom) {
        requireKnownStation(originId);
        Map<String, Journey> best = new HashMap<>();
        best.put(originId, Journey.stayingPut(availableFrom));

        for (Trip trip : timetable.trips()) {
            StopTime boarding = null;
            for (StopTime stop : trip.stopTimes()) {
                if (boarding != null) {
                    Journey journey = Journey.direct(ride(trip, boarding, stop));
                    best.merge(stop.stationId(), journey,
                            (current, candidate) -> candidate.arrival() < current.arrival() ? candidate : current);
                } else if (stop.stationId().equals(originId) && stop.departure() >= availableFrom) {
                    boarding = stop;
                }
            }
        }
        return best;
    }

    /** For each station, the journey that leaves latest and still reaches home by the deadline. */
    public Map<String, Journey> latestDepartures(String homeId, int homeBy) {
        requireKnownStation(homeId);
        Map<String, Journey> best = new HashMap<>();
        best.put(homeId, Journey.stayingPut(homeBy));

        for (Trip trip : timetable.trips()) {
            StopTime alighting = null;
            // Reading the trip from its last stop finds where to get off before where to board.
            for (StopTime stop : trip.stopTimes().reversed()) {
                if (alighting != null) {
                    Journey journey = Journey.direct(ride(trip, stop, alighting));
                    best.merge(stop.stationId(), journey,
                            (current, candidate) -> candidate.departure() > current.departure() ? candidate : current);
                } else if (stop.stationId().equals(homeId) && stop.arrival() <= homeBy) {
                    alighting = stop;
                }
            }
        }
        return best;
    }

    public List<Station> stations() {
        return timetable.stations();
    }

    private static Ride ride(Trip trip, StopTime from, StopTime to) {
        return new Ride(trip.id(), from.stationId(), from.departure(), to.stationId(), to.arrival());
    }

    private void requireKnownStation(String stationId) {
        if (timetable.stations().stream().noneMatch(station -> station.id().equals(stationId))) {
            throw new IllegalArgumentException("Unknown station " + stationId);
        }
    }
}
