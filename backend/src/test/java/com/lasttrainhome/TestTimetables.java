package com.lasttrainhome;

import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.util.Arrays;
import java.util.List;

/** Builds small timetables for tests. */
public final class TestTimetables {

    private TestTimetables() {
    }

    /** Creates a timetable whose stations are exactly those the trips visit. */
    public static Timetable timetable(Trip... trips) {
        List<Station> stations = Arrays.stream(trips)
                .flatMap(trip -> trip.stopTimes().stream())
                .map(StopTime::stationId)
                .distinct()
                .map(id -> new Station(id, id))
                .toList();
        return new Timetable(stations, List.of(trips));
    }

    /** Each stop is written "STATION 18:05:00", or "STATION 18:05:00 18:06:00" when the train waits. */
    public static Trip trip(String id, String... stops) {
        return new Trip(id, Arrays.stream(stops).map(TestTimetables::stop).toList());
    }

    private static StopTime stop(String text) {
        String[] parts = text.split(" ");
        return new StopTime(parts[0], ServiceTime.parse(parts[1]), ServiceTime.parse(parts[parts.length - 1]));
    }
}
