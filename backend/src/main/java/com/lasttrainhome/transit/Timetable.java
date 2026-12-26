package com.lasttrainhome.transit;

import java.util.Comparator;
import java.util.List;

/** An immutable timetable. Sorting by ID keeps results independent of row order in the source file. */
public record Timetable(List<Station> stations, List<Trip> trips) {

    public Timetable {
        stations = stations.stream().sorted(Comparator.comparing(Station::id)).toList();
        trips = trips.stream().sorted(Comparator.comparing(Trip::id)).toList();
    }
}
