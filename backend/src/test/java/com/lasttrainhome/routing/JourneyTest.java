package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.describe;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lasttrainhome.routing.StationTime.Checked;
import com.lasttrainhome.transit.FeedInfo;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TransferRules;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Checks the journeys built from a search. Checked also compares each one with the timetable. */
class JourneyTest {

    private static final int EVENING = at("18:00:00");
    private static final int LATE = at("23:00:00");
    private static final int TWO_MINUTES = 120;

    private final Timetable twoLines = timetable(Map.of("M/1", Map.of("M/2", 180)),
            trip("RED", "X/1 19:00:00", "A/1 19:05:00 19:06:00", "B/1 19:10:00", "M/1 19:20:00 19:21:00", "END/1 19:40:00"),
            trip("BLUE", "START/2 19:10:00", "M/2 19:28:00 19:30:00", "C/2 19:36:00", "Z/2 19:45:00"));

    @Test
    void describesEveryPartOfAJourneyWithAChange() {
        Journey journey = outbound(twoLines, "X", "Z", 1);

        assertEquals("X", journey.originId());
        assertEquals("Z", journey.destinationId());
        assertEquals(at("19:00:00"), journey.departure());
        assertEquals(at("19:45:00"), journey.arrival());
        assertEquals(List.of("RED 2027-01-15 X 19:00:00 M 19:20:00", "BLUE 2027-01-15 M 19:30:00 Z 19:45:00"),
                journey.rides().stream().map(ride -> describe(ride)).toList());
        assertEquals(List.of("A", "B"),
                journey.rides().getFirst().intermediateStops().stream().map(StopTime::stationId).toList());
        assertEquals("M/1", journey.rides().getFirst().alighting().platformId());
        assertEquals("M/2", journey.rides().getLast().boarding().platformId());
        // Ten minutes between trains: three to walk, and seven to wait, which includes the buffer.
        assertEquals(List.of(new Change("M", 180, 420, false)), journey.changes());
        assertEquals(45 * 60, journey.durationSeconds());
        assertEquals(180, journey.walkingSeconds());
        assertEquals(420, journey.waitingSeconds());
    }

    @Test
    void anAssumedWalkIsMarkedOnTheChange() {
        TransferRules assumed = new TransferRules(Map.of("M/1", Map.of("M/2", new Walk(180, true))));
        Timetable simulation = new Timetable(twoLines.stations(), twoLines.services(), twoLines.trips(), assumed, FeedInfo.NONE);

        assertEquals(List.of(new Change("M", 180, 420, true)), outbound(simulation, "X", "Z", 1).changes());
        assertEquals(List.of(new Change("M", 180, 420, true)), homeward(simulation, "X", "Z", 1).changes());
    }

    @Test
    void bothDirectionsBuildTheSameJourneyWhenThereIsOnlyOne() {
        assertEquals(outbound(twoLines, "X", "Z", 1), homeward(twoLines, "X", "Z", 1));
    }

    @Test
    void stayingOnATrainIsOneRide() {
        Journey journey = outbound(twoLines, "X", "END", 3);

        assertEquals(1, journey.rides().size());
        assertEquals(5, journey.rides().getFirst().stops().size());
        assertEquals(List.of(), journey.changes());
        assertEquals(journey, homeward(twoLines, "X", "END", 3));
    }

    @Test
    void buildsJourneysWithSeveralChanges() {
        Timetable chain = timetable(
                trip("T1", "A 19:00:00", "B 19:10:00"), trip("T2", "B 19:15:00", "C 19:25:00"),
                trip("T3", "C 19:30:00", "D 19:40:00"), trip("T4", "D 19:45:00", "E 19:55:00"));

        for (Journey journey : List.of(outbound(chain, "A", "E", 3), homeward(chain, "A", "E", 3))) {
            assertEquals(List.of("T1", "T2", "T3", "T4"), journey.rides().stream().map(Ride::tripId).toList());
            assertEquals(List.of("B", "C", "D"), journey.changes().stream().map(Change::stationId).toList());
        }
        assertFalse(new GraphRouter(chain, DATE, TWO_MINUTES).earliestArrivals("A", EVENING, LATE, 2).reaches("E"));
    }

    @Test
    void nobodyTravelsWhenOriginAndDestinationAreTheSame() {
        assertEquals(new Journey("X", "X", EVENING, EVENING, List.of(), List.of()), outbound(twoLines, "X", "X", 1));
        assertEquals(new Journey("X", "X", LATE, LATE, List.of(), List.of()), homeward(twoLines, "X", "X", 1));
    }

    @Test
    void askingForAnUnreachableJourneyIsAnError() {
        JourneySearch search = new GraphRouter(twoLines, DATE, TWO_MINUTES).earliestArrivals("Z", EVENING, LATE, 3);

        assertFalse(search.reaches("X"));
        assertThrows(IllegalArgumentException.class, () -> search.journey("X"));
        assertThrows(IllegalArgumentException.class, () -> search.time("X"));
    }

    @Test
    void aJourneyAcrossMidnightKeepsBothServiceDates() {
        Service friday = new Service("FRI", Set.of(), DATE, DATE, Set.of(DATE), Set.of());
        Service saturday = new Service("SAT", Set.of(), DATE.plusDays(1), DATE.plusDays(1), Set.of(DATE.plusDays(1)), Set.of());
        Timetable night = timetable(List.of(friday, saturday),
                tripOn("FRI", "LATE", "X 23:40:00", "M 23:58:00"), tripOn("SAT", "FIRST", "M 00:03:00", "Z 00:20:00"));

        Journey journey = new Checked(night, DATE, TWO_MINUTES).latestDepartures("Z", EVENING, at("25:00:00"), 1).get("X").journey();
        assertEquals(List.of("LATE 2027-01-15 X 23:40:00 M 23:58:00", "FIRST 2027-01-16 M 24:03:00 Z 24:20:00"),
                journey.rides().stream().map(ride -> describe(ride)).toList());
        assertEquals(40 * 60, journey.durationSeconds());
    }

    @Test
    void goesHomeOnTheNextTrainInsteadOfWaitingForTheLastOne() {
        Timetable longWait = timetable(
                trip("T1", "PARK 20:00:00", "M 20:20:00"),
                trip("T2", "M 20:30:00", "HOME 20:50:00"),
                trip("T3", "M 22:30:00", "HOME 22:50:00"));

        Journey journey = homeward(longWait, "PARK", "HOME", 2);
        assertEquals(at("20:00:00"), journey.departure());
        assertEquals(at("20:50:00"), journey.arrival());
    }

    @Test
    void goesHomeOnAnExpressThatOvertakesTheNextTrain() {
        Timetable overtaking = timetable(
                trip("T1", "PARK 20:00:00", "M 20:20:00"),
                trip("SLOW", "M 20:30:00", "HOME 22:00:00"),
                trip("FAST", "M 20:40:00", "HOME 21:00:00"));

        assertEquals("FAST", homeward(overtaking, "PARK", "HOME", 2).rides().getLast().tripId());
    }

    @Test
    void leavingLaterAndChangingLessStillComeBeforeArrivingEarlier() {
        Timetable timetable = timetable(
                trip("EARLY", "PARK 20:00:00", "HOME 20:10:00"),
                trip("DIRECT", "PARK 21:00:00", "HOME 22:30:00"),
                trip("FIRST", "PARK 21:00:00", "M 21:10:00"), trip("SECOND", "M 21:20:00", "HOME 21:30:00"));

        Journey journey = homeward(timetable, "PARK", "HOME", 3);
        assertEquals(List.of("DIRECT"), journey.rides().stream().map(Ride::tripId).toList());
    }

    private static Journey outbound(Timetable timetable, String from, String to, int maxChanges) {
        return new Checked(timetable, DATE, TWO_MINUTES).earliestArrivals(from, EVENING, LATE, maxChanges).get(to).journey();
    }

    private static Journey homeward(Timetable timetable, String from, String to, int maxChanges) {
        return new Checked(timetable, DATE, TWO_MINUTES).latestDepartures(to, EVENING, LATE, maxChanges).get(from).journey();
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
