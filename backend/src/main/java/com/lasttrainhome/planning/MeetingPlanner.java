package com.lasttrainhome.planning;

import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.routing.DirectRouter;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Finds stations where everyone can meet for long enough and still get home. */
public final class MeetingPlanner {

    private static final Comparator<Meeting> LONGEST_FIRST =
            Comparator.comparingInt(Meeting::durationSeconds).reversed()
                    .thenComparing(meeting -> meeting.station().id());

    private final Timetable timetable;

    public MeetingPlanner(Timetable timetable) {
        this.timetable = timetable;
    }

    /** Finds every station that meets the minimum on the travel date, longest meeting first. */
    public MeetingResult findMeetings(LocalDate travelDate, List<Participant> participants, int minimumSeconds) {
        if (participants.isEmpty() || minimumSeconds <= 0) {
            throw new IllegalArgumentException("A meeting needs participants and a positive minimum duration");
        }
        if (!timetable.covers(travelDate)) {
            return new MeetingResult(Outcome.DATE_NOT_COVERED, List.of(), false);
        }
        DirectRouter router = new DirectRouter(timetable, travelDate);
        // Two searches per person cover every station, so none are repeated in the loop below.
        List<Reach> reaches = participants.stream()
                .map(person -> new Reach(person,
                        router.earliestArrivals(person.originId(), person.availableFrom()),
                        router.latestDepartures(person.homeId(), person.homeBy())))
                .toList();

        List<Meeting> meetings = timetable.stations().stream()
                .map(station -> meetingAt(station, reaches))
                .flatMap(Optional::stream)
                .filter(meeting -> meeting.durationSeconds() >= minimumSeconds)
                .sorted(LONGEST_FIRST)
                .toList();
        boolean complete = participants.stream()
                .allMatch(person -> timetable.coversWindow(travelDate, person.availableFrom(), person.homeBy()));
        return new MeetingResult(outcome(travelDate, meetings), meetings, complete);
    }

    private Outcome outcome(LocalDate travelDate, List<Meeting> meetings) {
        // Checked first because the previous day's late trains can work on a day with no service.
        if (!meetings.isEmpty()) {
            return Outcome.FOUND;
        }
        return timetable.hasTrainsOn(travelDate) ? Outcome.NO_MEETING : Outcome.NO_SERVICE;
    }

    /** Empty when someone cannot reach the station or cannot get home from it. */
    private Optional<Meeting> meetingAt(Station station, List<Reach> reaches) {
        int start = Integer.MIN_VALUE;
        int end = Integer.MAX_VALUE;
        List<Itinerary> itineraries = new ArrayList<>();
        for (Reach reach : reaches) {
            Journey outbound = reach.outbound().get(station.id());
            Journey homeward = reach.homeward().get(station.id());
            if (outbound == null || homeward == null) {
                return Optional.empty();
            }
            start = Math.max(start, outbound.arrival());
            end = Math.min(end, homeward.departure());
            itineraries.add(new Itinerary(reach.participant(), outbound, homeward));
        }
        return Optional.of(new Meeting(station, start, end, itineraries));
    }

    /** One person's best journey to and from each station. */
    private record Reach(Participant participant, Map<String, Journey> outbound, Map<String, Journey> homeward) {
    }
}
