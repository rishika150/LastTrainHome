package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TrainRun;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the best journeys that use a single train on one travel date.
 *
 * <p>Times count from midnight at the start of that date, so 25:10:00 is 01:10 the next morning.
 *
 * <p>Each search reads the trains once and answers for every station together.
 * Stations that cannot be reached are absent from the result.
 */
public final class DirectRouter {

    private final Timetable timetable;
    private final List<TrainRun> runs;

    public DirectRouter(Timetable timetable, LocalDate travelDate) {
        this.timetable = timetable;
        this.runs = timetable.runsFor(travelDate);
    }

    /** For each station, the journey from the origin that arrives earliest. */
    public Map<String, Journey> earliestArrivals(String originId, int availableFrom) {
        requireKnownStation(originId);
        Map<String, Journey> best = new HashMap<>();
        best.put(originId, Journey.stayingPut(availableFrom));

        for (TrainRun run : runs) {
            StopTime boarding = null;
            for (StopTime stop : run.stopTimes()) {
                if (boarding != null) {
                    if (stop.canAlight()) {
                        Journey journey = Journey.direct(ride(run, boarding, stop));
                        best.merge(stop.stationId(), journey,
                                (current, candidate) -> candidate.arrival() < current.arrival() ? candidate : current);
                    }
                } else if (stop.stationId().equals(originId) && stop.canBoard() && stop.departure() >= availableFrom) {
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

        for (TrainRun run : runs) {
            StopTime alighting = null;
            // Reading the run from its last stop finds where to get off before where to board.
            for (StopTime stop : run.stopTimes().reversed()) {
                if (alighting != null) {
                    if (stop.canBoard()) {
                        Journey journey = Journey.direct(ride(run, stop, alighting));
                        best.merge(stop.stationId(), journey,
                                (current, candidate) -> candidate.departure() > current.departure() ? candidate : current);
                    }
                } else if (stop.stationId().equals(homeId) && stop.canAlight() && stop.arrival() <= homeBy) {
                    alighting = stop;
                }
            }
        }
        return best;
    }

    private static Ride ride(TrainRun run, StopTime from, StopTime to) {
        return new Ride(run.tripId(), run.serviceDate(), from.stationId(), from.departure(), to.stationId(), to.arrival());
    }

    private void requireKnownStation(String stationId) {
        if (timetable.stations().stream().noneMatch(station -> station.id().equals(stationId))) {
            throw new IllegalArgumentException("Unknown station " + stationId);
        }
    }
}
