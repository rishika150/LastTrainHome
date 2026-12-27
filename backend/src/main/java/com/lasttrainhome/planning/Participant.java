package com.lasttrainhome.planning;

import static com.lasttrainhome.routing.GraphRouter.MAX_CHANGES;
import static com.lasttrainhome.transit.Timetable.SECONDS_PER_DAY;

/**
 * Someone joining the meeting. Times are seconds from midnight on the travel date. A deadline of
 * 25:30:00 is 01:30 the next morning. The limit on changes applies to each direction separately.
 */
public record Participant(String name, String originId, String homeId, int availableFrom, int homeBy,
        int maxChanges) {

    public Participant {
        if (availableFrom < 0 || availableFrom >= SECONDS_PER_DAY) {
            throw new IllegalArgumentException(name + " must be available from a time on the travel date");
        }
        if (homeBy <= availableFrom || homeBy - availableFrom > SECONDS_PER_DAY) {
            throw new IllegalArgumentException(name + " must have a home deadline within 24 hours of being available");
        }
        if (maxChanges < 0 || maxChanges > MAX_CHANGES) {
            throw new IllegalArgumentException(name + " must allow between 0 and " + MAX_CHANGES + " changes");
        }
    }
}
