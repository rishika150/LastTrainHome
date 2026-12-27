package com.lasttrainhome.planning;

import com.lasttrainhome.planning.GroupSearch.Overlap;
import com.lasttrainhome.planning.GroupSearch.PersonSearch;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.routing.GraphRouter;
import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.routing.Router;
import com.lasttrainhome.transit.DatasetInfo;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Finds the best stations where everyone can meet for long enough and still get home.
 *
 * <p>A planner uses the snapshot it was given for every search and journey, whatever happens to the
 * timetable store meanwhile. It keeps nothing between requests, so many can share it.
 */
public final class MeetingPlanner {

    private static final int SMALLEST_GROUP = 2;
    private static final int LARGEST_GROUP = 8;
    private static final int MOST_MEETINGS = 3;

    private final DatasetInfo dataset;
    private final Timetable timetable;
    private final RouterSource routers;

    public MeetingPlanner(TimetableSnapshot snapshot) {
        this(snapshot, (travelDate, bufferSeconds, until) ->
                new GraphRouter(snapshot.timetable(), travelDate, bufferSeconds, until));
    }

    /** Uses routers from elsewhere, which must be for the snapshot's timetable. */
    public MeetingPlanner(TimetableSnapshot snapshot, RouterSource routers) {
        dataset = snapshot.dataset();
        timetable = snapshot.timetable();
        this.routers = routers;
    }

    /**
     * Finds up to three stations for a group on the travel date, best first: the longest meeting,
     * then the smallest reserved time for whoever reserves the most, then the fewest changes, then
     * the station ID. The group's buffer is extra time allowed for each change of train.
     */
    public MeetingResult findMeetings(
            LocalDate travelDate, List<Participant> participants, int minimumSeconds, int bufferSeconds) {
        requireValid(participants, minimumSeconds);
        if (!timetable.covers(travelDate)) {
            return new MeetingResult(dataset, Outcome.DATE_NOT_COVERED, List.of(), Optional.empty(), false);
        }
        // Suggestions may move a deadline, so the trains for the latest one are needed as well.
        int latest = participants.stream().mapToInt(Participant::homeBy).max().orElseThrow() + SuggestionFinder.LARGEST_CHANGE;
        Router router = routers.routerFor(travelDate, bufferSeconds, latest);
        GroupSearch group = new GroupSearch(router, timetable.stations(), participants);
        List<Overlap> ranked = group.rankedStations();
        boolean complete = participants.stream()
                .allMatch(person -> timetable.coversWindow(travelDate, person.availableFrom(), person.homeBy()));

        // Journeys are built only for the stations that are shown.
        List<Meeting> meetings = ranked.stream()
                .filter(overlap -> overlap.durationSeconds() >= minimumSeconds)
                .limit(MOST_MEETINGS)
                .map(overlap -> meeting(router, group, overlap))
                .toList();
        if (!meetings.isEmpty()) {
            return new MeetingResult(dataset, Outcome.FOUND, meetings, Optional.empty(), complete);
        }

        Optional<Meeting> closest = ranked.stream().findFirst().map(overlap -> meeting(router, group, overlap));
        boolean anyoneMeets = closest.isPresent() && closest.get().durationSeconds() >= 0;
        Obstacle obstacle = new Obstacle(closest,
                anyoneMeets ? OptionalInt.of(minimumSeconds - closest.get().durationSeconds()) : OptionalInt.empty(),
                closest.isPresent() ? List.of() : group.blockedBy(),
                new SuggestionFinder(timetable, travelDate, group, minimumSeconds).find());
        return new MeetingResult(dataset, reason(travelDate, participants, closest, anyoneMeets), List.of(), Optional.of(obstacle), complete);
    }

    private Outcome reason(LocalDate travelDate, List<Participant> participants, Optional<Meeting> closest, boolean anyoneMeets) {
        if (anyoneMeets) {
            return Outcome.TOO_SHORT;
        }
        // Checked before the others because it explains them. Trains of the night before or of the next morning count as well.
        if (!timetable.hasTrainsOn(travelDate) && participants.stream().noneMatch(person ->
                timetable.hasRideBetween(travelDate, person.availableFrom(), person.homeBy()))) {
            return Outcome.NO_SERVICE;
        }
        return closest.isPresent() ? Outcome.NO_SHARED_TIME : Outcome.UNREACHABLE;
    }

    private static Meeting meeting(Router router, GroupSearch group, Overlap overlap) {
        String stationId = overlap.station().id();
        List<Itinerary> itineraries = group.people().stream()
                .map(person -> itinerary(router, person, stationId))
                .toList();
        return new Meeting(overlap.station(), overlap.start(), overlap.end(), itineraries);
    }

    private static Itinerary itinerary(Router router, PersonSearch person, String stationId) {
        Participant participant = person.participant();
        Journey homeward = person.homeward().journey(stationId);
        List<MissedConnection> missed = new ArrayList<>();
        for (int change = 0; change < homeward.changes().size(); change++) {
            missed.add(new MissedConnection(homeward.changes().get(change).stationId(), homeward.rides().get(change + 1),
                    router.afterMissing(homeward, change, participant.homeBy(), participant.maxChanges())));
        }
        return new Itinerary(participant, person.outbound().journey(stationId), homeward, missed);
    }

    private static void requireValid(List<Participant> participants, int minimumSeconds) {
        if (participants.size() < SMALLEST_GROUP || participants.size() > LARGEST_GROUP) {
            throw new IllegalArgumentException("A group needs between " + SMALLEST_GROUP + " and " + LARGEST_GROUP + " people");
        }
        if (participants.stream().map(Participant::name).distinct().count() < participants.size()) {
            throw new IllegalArgumentException("Everyone in a group needs a different name");
        }
        if (minimumSeconds <= 0) {
            throw new IllegalArgumentException("A meeting needs a positive minimum duration");
        }
    }
}
