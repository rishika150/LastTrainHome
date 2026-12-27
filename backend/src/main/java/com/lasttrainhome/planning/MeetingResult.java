package com.lasttrainhome.planning;

import com.lasttrainhome.transit.DatasetInfo;
import java.util.List;

/**
 * The meetings found, best first, or the reason there are none. The dataset says which timetable was
 * used and whether it is a simulation.
 *
 * <p>When {@code complete} is false, someone's time window reaches a date the timetable does not
 * cover. Meetings shown are still possible, but a longer one may exist, and so may one where none
 * was found.
 */
public record MeetingResult(DatasetInfo dataset, Outcome outcome, List<Meeting> meetings, boolean complete) {

    public enum Outcome {
        FOUND,
        /** The timetable says nothing about the travel date, so no answer can be given. */
        DATE_NOT_COVERED,
        /** The timetable covers the travel date, but none of that date's trains run. */
        NO_SERVICE,
        /** Trains run, but no station gives everyone a long enough meeting. */
        NO_MEETING
    }

    public MeetingResult {
        meetings = List.copyOf(meetings);
    }
}
