package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.describe;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lasttrainhome.transit.ServiceTime;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DirectRouterTest {

    private static final int ONE_SECOND = 1;

    private final DirectRouter line = new DirectRouter(timetable(
            trip("T1", "X 10:00:00", "Y 10:10:00 10:12:00", "Z 10:30:00")), DATE);

    @Test
    void oneSearchReachesEveryLaterStop() {
        Map<String, Journey> arrivals = line.earliestArrivals("X", at("09:55:00"));

        assertEquals(at("10:10:00"), arrivals.get("Y").arrival());
        assertEquals(at("10:30:00"), arrivals.get("Z").arrival());
        assertEquals(describe("T1", DATE, "X", at("10:00:00"), "Z", at("10:30:00")), describe(arrivals.get("Z").rides().getFirst()));
    }

    @Test
    void oneSearchFindsEveryEarlierStopOnTheWayHome() {
        Map<String, Journey> departures = line.latestDepartures("Z", at("11:00:00"));

        assertEquals(at("10:00:00"), departures.get("X").departure());
        assertEquals(at("10:12:00"), departures.get("Y").departure());
        assertEquals(describe("T1", DATE, "Y", at("10:12:00"), "Z", at("10:30:00")), describe(departures.get("Y").rides().getFirst()));
    }

    @Test
    void boardingIsPossibleAtTheExactDepartureButNotOneSecondLater() {
        assertEquals(Set.of("X", "Y", "Z"), line.earliestArrivals("X", at("10:00:00")).keySet());
        assertEquals(Set.of("X"), line.earliestArrivals("X", at("10:00:00") + ONE_SECOND).keySet());
    }

    @Test
    void aWaitingTrainCanBeBoardedUntilItLeaves() {
        assertEquals(Set.of("Y", "Z"), line.earliestArrivals("Y", at("10:12:00")).keySet());
        assertEquals(Set.of("Y"), line.earliestArrivals("Y", at("10:12:00") + ONE_SECOND).keySet());
    }

    @Test
    void arrivingExactlyAtTheDeadlineCountsButOneSecondLateDoesNot() {
        assertEquals(Set.of("X", "Y", "Z"), line.latestDepartures("Z", at("10:30:00")).keySet());
        assertEquals(Set.of("Z"), line.latestDepartures("Z", at("10:30:00") - ONE_SECOND).keySet());
    }

    @Test
    void trainsDoNotRunBackwards() {
        assertEquals(Set.of("Z"), line.earliestArrivals("Z", 0).keySet());
        assertEquals(Set.of("X"), line.latestDepartures("X", at("23:00:00")).keySet());
    }

    @Test
    void someoneAlreadyThereDoesNotTravel() {
        assertEquals(Journey.stayingPut("X", 100), line.earliestArrivals("X", 100).get("X"));
        assertEquals(Journey.stayingPut("Z", 200), line.latestDepartures("Z", 200).get("Z"));
    }

    @Test
    void choosesTheFirstToArriveNotTheFirstToLeave() {
        DirectRouter router = new DirectRouter(timetable(
                trip("A-SLOW", "X 10:00:00", "Y 10:40:00"),
                trip("B-FAST", "X 10:10:00", "Y 10:25:00")), DATE);

        assertEquals("B-FAST", router.earliestArrivals("X", at("09:00:00")).get("Y").rides().getFirst().tripId());
    }

    @Test
    void choosesTheLastToLeaveNotTheLastToArrive() {
        DirectRouter router = new DirectRouter(timetable(
                trip("A-SLOW", "X 10:00:00", "Y 10:40:00"),
                trip("B-FAST", "X 10:10:00", "Y 10:25:00"),
                trip("C-TOO-LATE", "X 10:30:00", "Y 11:01:00")), DATE);

        assertEquals("B-FAST", router.latestDepartures("Y", at("11:00:00")).get("X").rides().getFirst().tripId());
    }

    @Test
    void equallyGoodTrainsAreChosenByIdWhateverTheirOrder() {
        DirectRouter router = new DirectRouter(timetable(
                trip("T2", "X 10:00:00", "Y 10:20:00"),
                trip("T1", "X 10:00:00", "Y 10:20:00")), DATE);

        assertEquals("T1", router.earliestArrivals("X", 0).get("Y").rides().getFirst().tripId());
        assertEquals("T1", router.latestDepartures("Y", at("11:00:00")).get("X").rides().getFirst().tripId());
    }

    @Test
    void findsTrainsThatRunPastMidnight() {
        DirectRouter router = new DirectRouter(timetable(trip("LATE", "X 23:50:00", "Y 24:20:00")), DATE);

        assertEquals(at("24:20:00"), router.earliestArrivals("X", at("23:45:00")).get("Y").arrival());
        assertEquals(at("23:50:00"), router.latestDepartures("Y", at("24:30:00")).get("X").departure());
        assertFalse(router.latestDepartures("Y", at("24:10:00")).containsKey("X"));
    }

    @Test
    void aStationVisitedTwiceUsesTheUsefulVisit() {
        DirectRouter router = new DirectRouter(timetable(
                trip("LOOP", "X 10:00:00", "Y 10:10:00", "X 10:20:00", "Z 10:30:00", "Y 10:40:00")), DATE);

        assertEquals(at("10:40:00"), router.earliestArrivals("X", at("10:05:00")).get("Y").arrival());
        assertEquals(at("10:20:00"), router.latestDepartures("Y", at("11:00:00")).get("X").departure());
        assertEquals(at("10:00:00"), router.latestDepartures("Y", at("10:15:00")).get("X").departure());
    }

    @Test
    void doesNotCombineTwoTrains() {
        DirectRouter router = new DirectRouter(timetable(
                trip("T1", "X 10:00:00", "Y 10:10:00"),
                trip("T2", "Y 10:30:00", "Z 10:40:00")), DATE);

        assertFalse(router.earliestArrivals("X", 0).containsKey("Z"));
        assertFalse(router.latestDepartures("Z", at("12:00:00")).containsKey("X"));
    }

    @Test
    void respectsBoardingAndAlightingRestrictions() {
        DirectRouter router = new DirectRouter(timetable(
                trip("T", "A 10:00:00 no-board", "B 10:10:00", "C 10:20:00 no-alight", "D 10:30:00")), DATE);

        assertEquals(Set.of("A"), router.earliestArrivals("A", 0).keySet());
        assertEquals(Set.of("B", "D"), router.earliestArrivals("B", 0).keySet());
        assertEquals(Set.of("B", "C", "D"), router.latestDepartures("D", at("11:00:00")).keySet());
        assertEquals(Set.of("C"), router.latestDepartures("C", at("11:00:00")).keySet());
    }

    @Test
    void anUnknownStationIsAnErrorRatherThanUnreachable() {
        assertThrows(IllegalArgumentException.class, () -> line.earliestArrivals("NOWHERE", 0));
        assertThrows(IllegalArgumentException.class, () -> line.latestDepartures("NOWHERE", 0));
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
