package com.lasttrainhome.planning;

import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.routing.GraphRouter;
import com.lasttrainhome.routing.JourneySearch;
import com.lasttrainhome.transit.DatasetInfo;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Finds stations where everyone can meet for long enough and still get home.
 *
 * <p>A planner uses the snapshot it was given for every search and journey, whatever happens to the
 * timetable store meanwhile. Create one for each request from the store's current snapshot.
 */
public final class MeetingPlanner {

    private static final Comparator<Overlap> LONGEST_FIRST =
            Comparator.comparingInt((Overlap overlap) -> overlap.end() - overlap.start()).reversed()
                    .thenComparing(overlap -> overlap.station().id());

    private final DatasetInfo dataset;
    private final Timetable timetable;

    public MeetingPlanner(TimetableSnapshot snapshot) {
        dataset = snapshot.dataset();
        timetable = snapshot.timetable();
    }

    /**
     * Finds every station that meets the minimum on the travel date, longest meeting first. The
     * group's buffer is extra time allowed for each change of train.
     */
    public MeetingResult findMeetings(
            LocalDate travelDate, List<Participant> participants, int minimumSeconds, int bufferSeconds) {
        if (participants.isEmpty() || minimumSeconds <= 0) {
            throw new IllegalArgumentException("A meeting needs participants and a positive minimum duration");
        }
        if (!timetable.covers(travelDate)) {
            return new MeetingResult(dataset, Outcome.DATE_NOT_COVERED, List.of(), false);
        }
        GraphRouter router = new GraphRouter(timetable, travelDate, bufferSeconds);
        // Two searches per person cover every station, so none are repeated for each station below.
        List<Searches> searches = participants.stream().map(person -> search(router, person)).toList();

        // Journeys are built after ranking, so stations that do not qualify cost nothing more.
        List<Meeting> meetings = timetable.stations().stream()
                .map(station -> overlapAt(station, searches))
                .flatMap(Optional::stream)
                .filter(overlap -> overlap.end() - overlap.start() >= minimumSeconds)
                .sorted(LONGEST_FIRST)
                .map(overlap -> meeting(overlap, searches))
                .toList();
        boolean complete = participants.stream()
                .allMatch(person -> timetable.coversWindow(travelDate, person.availableFrom(), person.homeBy()));
        return new MeetingResult(dataset, outcome(travelDate, meetings), meetings, complete);
    }

    private static Searches search(GraphRouter router, Participant person) {
        return new Searches(person,
                router.earliestArrivals(person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()),
                router.latestDepartures(person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
    }

    private Outcome outcome(LocalDate travelDate, List<Meeting> meetings) {
        // Checked first because the previous day's late trains can work on a day with no service.
        if (!meetings.isEmpty()) {
            return Outcome.FOUND;
        }
        return timetable.hasTrainsOn(travelDate) ? Outcome.NO_MEETING : Outcome.NO_SERVICE;
    }

    /** Empty when someone cannot reach the station or cannot get home from it. */
    private static Optional<Overlap> overlapAt(Station station, List<Searches> searches) {
        int start = Integer.MIN_VALUE;
        int end = Integer.MAX_VALUE;
        for (Searches search : searches) {
            if (!search.outbound().reaches(station.id()) || !search.homeward().reaches(station.id())) {
                return Optional.empty();
            }
            start = Math.max(start, search.outbound().time(station.id()));
            end = Math.min(end, search.homeward().time(station.id()));
        }
        return Optional.of(new Overlap(station, start, end));
    }

    private static Meeting meeting(Overlap overlap, List<Searches> searches) {
        String stationId = overlap.station().id();
        List<Itinerary> itineraries = searches.stream()
                .map(search -> new Itinerary(search.participant(),
                        search.outbound().journey(stationId), search.homeward().journey(stationId)))
                .toList();
        return new Meeting(overlap.station(), overlap.start(), overlap.end(), itineraries);
    }

    /** One person's best journeys to and from every station. */
    private record Searches(Participant participant, JourneySearch outbound, JourneySearch homeward) {
    }

    /** The time everyone can spend at a station, which is negative when their visits do not meet. */
    private record Overlap(Station station, int start, int end) {
    }
}
