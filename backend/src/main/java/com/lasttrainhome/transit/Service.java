package com.lasttrainhome.transit;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/**
 * The dates on which a group of trips runs: a weekly pattern between two dates, both included,
 * plus individual dates that were added or removed.
 */
public record Service(String id, Set<DayOfWeek> weekdays, LocalDate start, LocalDate end,
        Set<LocalDate> added, Set<LocalDate> removed) {

    public Service {
        weekdays = Set.copyOf(weekdays);
        added = Set.copyOf(added);
        removed = Set.copyOf(removed);
    }

    /** Whether the timetable says anything about this date, even that the service does not run. */
    public boolean covers(LocalDate date) {
        return isWithinRange(date) || added.contains(date);
    }

    public boolean runsOn(LocalDate date) {
        if (added.contains(date)) {
            return true;
        }
        return isWithinRange(date) && weekdays.contains(date.getDayOfWeek()) && !removed.contains(date);
    }

    private boolean isWithinRange(LocalDate date) {
        return !date.isBefore(start) && !date.isAfter(end);
    }
}
