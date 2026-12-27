package com.lasttrainhome.routing;

import com.lasttrainhome.JourneyChecker;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Summarises a search for tests, after checking every journey that it can build. */
record StationTime(int time, Journey journey) {

    /** A router together with what is needed to check its journeys. */
    record Checked(Timetable timetable, LocalDate date, int buffer, GraphRouter router) {

        Checked(Timetable timetable, LocalDate date, int buffer) {
            this(timetable, date, buffer, new GraphRouter(timetable, date, buffer));
        }

        Map<String, StationTime> earliestArrivals(String originId, int from, int until, int maxChanges) {
            return summarise(router.earliestArrivals(originId, from, until, maxChanges), true, from, until, maxChanges);
        }

        Map<String, StationTime> latestDepartures(String homeId, int from, int until, int maxChanges) {
            return summarise(router.latestDepartures(homeId, from, until, maxChanges), false, from, until, maxChanges);
        }

        private Map<String, StationTime> summarise(
                JourneySearch search, boolean arrivals, int from, int until, int maxChanges) {
            Map<String, StationTime> times = new HashMap<>();
            for (Station station : timetable.stations()) {
                if (search.reaches(station.id())) {
                    Journey journey = search.journey(station.id());
                    new JourneyChecker(timetable, date, buffer).check(journey, from, until, maxChanges);
                    int time = search.time(station.id());
                    if (time != (arrivals ? journey.arrival() : journey.departure())) {
                        throw new AssertionError("The journey does not match the time found for " + station.id());
                    }
                    times.put(station.id(), new StationTime(time, journey));
                }
            }
            return times;
        }
    }

    /** The train arrived on, when the time is an arrival, and otherwise the train departed on. */
    Ride train() {
        return time == journey.arrival() ? journey.rides().getLast() : journey.rides().getFirst();
    }

    int boardings() {
        return journey.rides().size();
    }

    BruteForceRouter.Best summary() {
        return new BruteForceRouter.Best(time, boardings(), journey.arrival());
    }
}
