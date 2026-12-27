package com.lasttrainhome.planning;

import com.lasttrainhome.transit.DatasetInfo;
import java.util.List;
import java.util.Optional;

/**
 * The best meetings, at most three, or the reason there are none. The dataset says which timetable
 * was used and whether it is a simulation.
 *
 * <p>When {@code complete} is false, someone's time window reaches a date the timetable does not
 * cover. Meetings shown are still possible, but a longer one may exist, and so may one where none
 * was found.
 */
public record MeetingResult(DatasetInfo dataset, Outcome outcome, List<Meeting> meetings, Optional<Obstacle> obstacle,
        boolean complete) {

    public enum Outcome {
        FOUND,
        /** The timetable says nothing about the travel date, so no answer can be given. */
        DATE_NOT_COVERED,
        /**
         * The timetable covers the travel date, but no train starts on it. Nobody can use one of the night
         * before or of the next morning in their time window either.
         */
        NO_SERVICE,
        /** There is no station that everyone can reach and still get home from. */
        UNREACHABLE,
        /** Everyone can use at least one station, but never at the same time. */
        NO_SHARED_TIME,
        /** Everyone can meet, but not for as long as requested. */
        TOO_SHORT
    }

    public MeetingResult {
        meetings = List.copyOf(meetings);
    }
}
