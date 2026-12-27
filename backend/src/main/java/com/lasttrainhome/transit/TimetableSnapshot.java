package com.lasttrainhome.transit;

/** A timetable together with its identity. */
public record TimetableSnapshot(DatasetInfo dataset, Timetable timetable) {
}
