package com.lasttrainhome;

import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Builds small timetables for tests. Unless a test supplies its own services, trains run only on
 * {@link #DATE}, so missing one does not lead to the same train a day later.
 */
public final class TestTimetables {

    /** A Friday. */
    public static final LocalDate DATE = LocalDate.of(2027, 1, 15);

    private static final Service ONE_DAY =
            new Service("ONE-DAY", Set.of(DATE.getDayOfWeek()), DATE, DATE, Set.of(), Set.of());

    private TestTimetables() {
    }

    /** Creates a timetable whose stations are exactly those the trips visit. */
    public static Timetable timetable(Trip... trips) {
        return timetable(List.of(ONE_DAY), trips);
    }

    public static Timetable timetable(List<Service> services, Trip... trips) {
        List<Station> stations = Arrays.stream(trips)
                .flatMap(trip -> trip.stopTimes().stream())
                .map(StopTime::stationId)
                .distinct()
                .map(id -> new Station(id, id))
                .toList();
        return new Timetable(stations, services, List.of(trips));
    }

    /** Each stop is written "STATION 18:05:00", or "STATION 18:05:00 18:06:00" when the train waits. */
    public static Trip trip(String id, String... stops) {
        return tripOn(ONE_DAY.id(), id, stops);
    }

    public static Trip tripOn(String serviceId, String id, String... stops) {
        return new Trip(id, serviceId, Arrays.stream(stops).map(TestTimetables::stop).toList());
    }

    private static StopTime stop(String text) {
        String[] parts = text.split(" ");
        return new StopTime(parts[0], ServiceTime.parse(parts[1]), ServiceTime.parse(parts[parts.length - 1]));
    }
}
