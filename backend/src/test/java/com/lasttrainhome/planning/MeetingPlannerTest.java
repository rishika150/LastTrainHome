package com.lasttrainhome.planning;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.snapshot;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lasttrainhome.JourneyChecker;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Trip;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeetingPlannerTest {

    private static final int MINUTE = 60;

    // P lives at M, so only Q's trains limit a meeting there.
    private static final Trip Q_OUT = trip("Q-OUT", "X 10:00:00", "M 10:20:00");
    private static final Trip Q_BACK = trip("Q-BACK", "M 11:20:00", "X 11:40:00");

    private final Participant p = person("P", "M", "10:00:00", "12:00:00");
    private final Participant q = person("Q", "X", "09:50:00", "12:00:00");

    @Test
    void meetsFromTheLastArrivalUntilTheFirstDeparture() {
        Meeting meeting = plan(List.of(p, q), 1, Q_OUT, Q_BACK).getFirst();

        assertEquals("M", meeting.station().id());
        assertEquals(ServiceTime.parse("10:20:00"), meeting.start());
        assertEquals(ServiceTime.parse("11:20:00"), meeting.end());
        assertEquals(List.of(), meeting.itineraries().get(0).outbound().rides());
        assertEquals("Q-BACK", meeting.itineraries().get(1).homeward().rides().getFirst().tripId());
    }

    @Test
    void theExactMinimumQualifiesButOneSecondMoreDoesNot() {
        assertEquals(1, plan(List.of(p, q), 60 * MINUTE, Q_OUT, Q_BACK).size());
        assertEquals(0, plan(List.of(p, q), 60 * MINUTE + 1, Q_OUT, Q_BACK).size());
    }

    @Test
    void aStationIsExcludedWhenOnePersonCannotGetHome() {
        assertEquals(List.of(), plan(List.of(p, q), 1, Q_OUT));
    }

    @Test
    void windowsThatNeverOverlapGiveNoMeeting() {
        Participant early = person("P", "M", "08:00:00", "10:10:00");

        assertEquals(List.of(), plan(List.of(early, q), 1, Q_OUT, Q_BACK));
    }

    @Test
    void aTouchingWindowIsNotAMeeting() {
        Participant leavesAsQArrives = person("P", "M", "08:00:00", "10:20:00");

        assertEquals(List.of(), plan(List.of(leavesAsQArrives, q), 1, Q_OUT, Q_BACK));
    }

    @Test
    void longerMeetingsComeFirstAndEqualOnesAreOrderedByStationId() {
        List<Participant> together = List.of(person("Q", "X", "10:00:00", "12:00:00"), person("R", "X", "10:00:00", "12:00:00"));
        List<Meeting> meetings = plan(together, 1,
                trip("OUT", "X 10:00:00", "SHORT 10:10:00", "TIE-2 10:20:00", "TIE-1 10:20:00"),
                trip("BACK-1", "SHORT 10:15:00", "X 10:30:00"),
                trip("BACK-2", "TIE-2 11:00:00", "X 11:30:00"),
                trip("BACK-3", "TIE-1 11:00:00", "X 11:30:00"));

        // SHORT would come fourth, and only three are returned.
        assertEquals(List.of("X", "TIE-1", "TIE-2"),
                meetings.stream().map(meeting -> meeting.station().id()).toList());
    }

    @Test
    void usesChangesWithinEachPersonsOwnLimit() {
        Trip[] trips = {
            trip("OUT-1", "X 10:00:00", "A 10:10:00"), trip("OUT-2", "A 10:15:00", "M 10:25:00"),
            trip("BACK-1", "M 11:30:00", "A 11:40:00"), trip("BACK-2", "A 11:45:00", "X 11:55:00")};
        Participant changesOnce = new Participant("Q", "X", "X", at("09:50:00"), at("12:00:00"), 1);

        Meeting meeting = planner(trips).findMeetings(DATE, List.of(p, changesOnce), 1, 120).meetings().getFirst();
        assertEquals("M", meeting.station().id());
        assertEquals(at("10:25:00"), meeting.start());
        assertEquals(at("11:30:00"), meeting.end());
        for (Itinerary itinerary : meeting.itineraries()) {
            Participant person = itinerary.participant();
            JourneyChecker checker = new JourneyChecker(timetable(trips), DATE, 120);
            checker.check(itinerary.outbound(), person.availableFrom(), person.homeBy(), person.maxChanges());
            checker.check(itinerary.homeward(), person.availableFrom(), person.homeBy(), person.maxChanges());
        }
        assertEquals(1, meeting.itineraries().getLast().homeward().changes().size());

        assertEquals(List.of(), planner(trips).findMeetings(DATE, List.of(p, q), 1, 120).meetings(), "no changes allowed");
        assertEquals(List.of(), planner(trips).findMeetings(DATE, List.of(p, changesOnce), 1, 301).meetings(),
                "a buffer longer than the five minutes between trains");
    }

    @Test
    void theChangeLimitAppliesToEachDirection() {
        Trip direct = trip("OUT", "X 10:00:00", "M 10:20:00");
        Trip[] changeOnTheWayHome = {direct,
            trip("BACK-1", "M 11:30:00", "A 11:40:00"), trip("BACK-2", "A 11:45:00", "X 11:55:00")};
        Trip[] changeOnTheWayThere = {Q_BACK,
            trip("OUT-1", "X 10:00:00", "A 10:10:00"), trip("OUT-2", "A 10:15:00", "M 10:25:00")};
        Participant changesOnce = new Participant("Q", "X", "X", at("09:50:00"), at("12:00:00"), 1);

        for (Trip[] trips : List.of(changeOnTheWayHome, changeOnTheWayThere)) {
            assertEquals(1, plan(List.of(p, changesOnce), 1, trips).size());
            assertEquals(0, plan(List.of(p, q), 1, trips).size());
        }
    }

    @Test
    void rejectsRequestsThatMakeNoSense() {
        assertThrows(IllegalArgumentException.class, () -> plan(List.of(), 1, Q_OUT));
        assertThrows(IllegalArgumentException.class, () -> plan(List.of(p, q), 0, Q_OUT));
        assertThrows(IllegalArgumentException.class, () -> person("P", "M", "10:00:00", "10:00:00"));
        assertThrows(IllegalArgumentException.class, () -> new Participant("P", "M", "M", 0, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new Participant("P", "M", "M", 0, 1, -1));
    }

    @Test
    void aWindowMustStartOnTheTravelDateAndLastAtMostADay() {
        person("P", "M", "00:00:00", "24:00:00");
        person("P", "M", "23:59:59", "47:59:59");

        assertThrows(IllegalArgumentException.class, () -> person("P", "M", "24:00:00", "25:00:00"));
        assertThrows(IllegalArgumentException.class, () -> person("P", "M", "10:00:00", "34:00:01"));
    }

    private static MeetingPlanner planner(Trip... trips) {
        return new MeetingPlanner(snapshot(timetable(trips)));
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }

    private static List<Meeting> plan(List<Participant> people, int minimumSeconds, Trip... trips) {
        return planner(trips).findMeetings(DATE, people, minimumSeconds, 0).meetings();
    }

    private static Participant person(String name, String station, String from, String until) {
        return new Participant(name, station, station, ServiceTime.parse(from), ServiceTime.parse(until), 0);
    }
}
