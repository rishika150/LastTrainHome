package com.lasttrainhome.planning;

import static com.lasttrainhome.transit.Timetable.SECONDS_PER_DAY;

/**
 * Someone joining the meeting. Times are seconds from midnight on the travel date. A deadline of
 * 25:30:00 is 01:30 the next morning.
 */
public record Participant(String name, String originId, String homeId, int availableFrom, int homeBy) {

    public Participant {
        if (availableFrom < 0 || availableFrom >= SECONDS_PER_DAY) {
            throw new IllegalArgumentException(name + " must be available from a time on the travel date");
        }
        if (homeBy <= availableFrom || homeBy - availableFrom > SECONDS_PER_DAY) {
            throw new IllegalArgumentException(name + " must have a home deadline within 24 hours of being available");
        }
    }
}
