package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.routing.StationTime.Checked;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Checks that changes respect walking times, bans, the group's buffer and boarding restrictions. */
class TransferRoutingTest {

    private static final int MORNING = at("09:00:00");
    private static final int NOON = at("12:00:00");
    private static final int TWO_MINUTES = 120;

    /** Changing from platform 1 to platform 2 takes three minutes. No other change is possible. */
    private static final Map<String, Map<String, Integer>> THREE_MINUTES = Map.of("M/1", Map.of("M/2", 180));

    private final Timetable station = timetable(THREE_MINUTES,
            trip("T1", "X 10:00:00", "M/1 10:20:00"),
            trip("T2", "M/2 10:24:00", "Z 10:44:00"),
            trip("T3", "M/2 10:25:00", "Z 10:50:00"),
            trip("T4", "M/2 10:30:00", "Z 10:45:00"));

    @Test
    void theBufferIsAddedToTheWalk() {
        assertTime("10:44:00", 2, "T2", router(station, 0).earliestArrivals("X", MORNING, NOON, 1).get("Z"));
        assertTime("10:45:00", 2, "T4", router(station, TWO_MINUTES).earliestArrivals("X", MORNING, NOON, 1).get("Z"));
    }

    @Test
    void theReverseSearchUsesTheSameConnections() {
        Map<String, StationTime> departures =
                router(station, TWO_MINUTES).latestDepartures("Z", MORNING, at("10:48:00"), 1);
        assertTime("10:30:00", 1, "T4", departures.get("M"));
        assertTime("10:00:00", 2, "T1", departures.get("X"));

        // Only T2 arrives in time, and the buffer makes it impossible to reach.
        assertTrue(router(station, 0).latestDepartures("Z", MORNING, at("10:44:00"), 1).containsKey("X"));
        assertFalse(router(station, TWO_MINUTES).latestDepartures("Z", MORNING, at("10:44:00"), 1).containsKey("X"));
    }

    @Test
    void theExactMinimumWorksButOneSecondLessDoesNot() {
        Trip onward = trip("T2", "M/2 10:25:00", "Z 10:40:00");
        Timetable exact = timetable(THREE_MINUTES, trip("T1", "X 10:00:00", "M/1 10:20:00"), onward);
        Timetable late = timetable(THREE_MINUTES, trip("T1", "X 10:00:00", "M/1 10:20:01"), onward);

        assertTrue(canTravel(exact, TWO_MINUTES));
        assertFalse(canTravel(late, TWO_MINUTES));
        assertFalse(canTravel(exact, TWO_MINUTES + 1));
    }

    @Test
    void theBufferAppliesOncePerChange() {
        Map<String, Map<String, Integer>> oneMinute = Map.of("M", Map.of("M", 60), "N", Map.of("N", 60));
        Timetable twoChanges = timetable(oneMinute,
                trip("T1", "X 10:00:00", "M 10:10:00"),
                trip("T2", "M 10:13:00", "N 10:20:00"),
                trip("T3", "N 10:23:00", "Z 10:30:00"));

        assertTrue(canTravel(twoChanges, TWO_MINUTES));
        assertFalse(canTravel(twoChanges, TWO_MINUTES + 1));
    }

    @Test
    void firstBoardingAndStayingAboardNeedNoInterchangeTime() {
        Timetable line = timetable(Map.of(), trip("T", "X 10:00:00", "M 10:10:00 10:10:30", "Z 10:20:00"));

        assertTime("10:20:00", 1, "T", router(line, 600).earliestArrivals("X", at("10:00:00"), NOON, 0).get("Z"));
        assertTime("10:00:00", 1, "T", router(line, 600).latestDepartures("Z", MORNING, at("10:20:00"), 0).get("X"));
    }

    @Test
    void walkingTimesCanDifferByDirection() {
        Map<String, Map<String, Integer>> uneven = Map.of("M/1", Map.of("M/2", 60), "M/2", Map.of("M/1", 600));
        Timetable timetable = timetable(uneven,
                trip("A1", "X 10:00:00", "M/1 10:10:00"), trip("A2", "M/2 10:12:00", "Z 10:20:00"),
                trip("B1", "P 10:00:00", "M/2 10:10:00"), trip("B2", "M/1 10:12:00", "Q 10:20:00"));

        assertTrue(router(timetable, 0).earliestArrivals("X", MORNING, NOON, 1).containsKey("Z"));
        assertFalse(router(timetable, 0).earliestArrivals("P", MORNING, NOON, 1).containsKey("Q"));
        assertFalse(router(timetable, 0).latestDepartures("Q", MORNING, NOON, 1).containsKey("P"));
    }

    @Test
    void aBannedChangeCannotBeReachedThroughAnotherPlatform() {
        // Walking 1 to 2 and 2 to 3 is allowed, but going straight from 1 to 3 is not.
        Map<String, Map<String, Integer>> rules = Map.of("M/1", Map.of("M/2", 60), "M/2", Map.of("M/3", 60));
        Timetable timetable = timetable(rules,
                trip("IN", "X 10:00:00", "M/1 10:10:00"),
                trip("OTHER", "M/2 10:15:00", "W 10:25:00"),
                trip("OUT", "M/3 10:30:00", "Z 10:40:00"));

        assertEquals(Set.of("X", "M", "W"), router(timetable, 0).earliestArrivals("X", MORNING, NOON, 3).keySet());
        assertEquals(Set.of("Z", "M"), router(timetable, 0).latestDepartures("Z", MORNING, NOON, 3).keySet());
    }

    @Test
    void aBannedChangeStaysBannedHoweverLongThePassengerWaits() {
        Timetable timetable = timetable(Map.of("N", Map.of("N", 0)),
                trip("IN", "X 10:00:00", "M 10:10:00"),
                trip("OUT-1", "M 10:15:00", "Z 10:25:00"),
                trip("OUT-2", "M 11:30:00", "Z 11:40:00"));

        assertFalse(canTravel(timetable, 0));
    }

    @Test
    void arrivalPlatformDecidesTheChangeNotTheEarliestArrival() {
        // The first train reaches M earlier but needs eight minutes to platform 2. The second needs one.
        Map<String, Map<String, Integer>> rules = Map.of("M/1", Map.of("M/2", 480), "M/2", Map.of("M/2", 60));
        Trip onward = trip("OUT", "M/2 10:05:00", "Z 10:30:00");
        Timetable both = timetable(rules,
                trip("EARLY", "X 09:30:00", "M/1 10:00:00"), trip("LATER", "X 09:30:00", "M/2 10:02:00"), onward);
        Timetable earlyOnly = timetable(rules, trip("EARLY", "X 09:30:00", "M/1 10:00:00"), onward);

        assertTrue(canTravel(both, 0));
        assertFalse(canTravel(earlyOnly, 0));
    }

    @Test
    void passengersCannotBoardWhereItIsNotAllowed() {
        Timetable timetable = timetable(
                trip("IN", "X 10:00:00", "M 10:10:00"),
                trip("PASSES", "W 10:00:00", "M 10:15:00 no-board", "Z 10:20:00"),
                trip("STOPS", "M 10:30:00", "Z 10:40:00"));

        assertTime("10:40:00", 2, "STOPS", router(timetable, 0).earliestArrivals("X", MORNING, NOON, 1).get("Z"));
        assertTime("10:20:00", 1, "PASSES", router(timetable, 0).earliestArrivals("W", MORNING, NOON, 1).get("Z"));
        assertFalse(router(timetable, 0).latestDepartures("Z", MORNING, at("10:25:00"), 1).containsKey("M"));
    }

    @Test
    void passengersCannotGetOffWhereItIsNotAllowed() {
        Timetable timetable = timetable(
                trip("IN", "X 10:00:00", "M 10:10:00 no-alight", "N 10:20:00"),
                trip("OUT", "M 10:30:00", "Z 10:40:00"));

        assertEquals(Set.of("X", "N"), router(timetable, 0).earliestArrivals("X", MORNING, NOON, 3).keySet());
        assertEquals(Set.of("M"), router(timetable, 0).latestDepartures("M", MORNING, NOON, 3).keySet());
    }

    @Test
    void aChangeCanCrossMidnightAndServiceDates() {
        Service friday = new Service("FRI", Set.of(), DATE, DATE, Set.of(DATE), Set.of());
        Service saturday = new Service("SAT", Set.of(), DATE.plusDays(1), DATE.plusDays(1), Set.of(DATE.plusDays(1)), Set.of());
        Timetable night = timetable(List.of(friday, saturday), Map.of("M/1", Map.of("M/2", 180)),
                tripOn("FRI", "LATE", "X 23:40:00", "M/1 23:58:00"), tripOn("SAT", "FIRST", "M/2 00:03:00", "Z 00:20:00"));

        StationTime arrival = router(night, TWO_MINUTES).earliestArrivals("X", at("23:00:00"), at("25:00:00"), 1).get("Z");
        assertTime("24:20:00", 2, "FIRST", arrival);
        assertEquals(DATE.plusDays(1), arrival.train().serviceDate());
        assertFalse(router(night, TWO_MINUTES + 1).earliestArrivals("X", at("23:00:00"), at("25:00:00"), 1).containsKey("Z"));
    }

    @Test
    void anotherBufferReusesTheTrainsAndGivesTheSameAnswersAsANewRouter() {
        EventGraph graph = new EventGraph(station.runsFor(DATE), station.transfers(), 0);
        assertTrue(graph.times() == graph.withBuffer(TWO_MINUTES).times());

        assertEquals(router(station, TWO_MINUTES).router().earliestArrivals("X", MORNING, NOON, 1).journey("Z"),
                new GraphRouter(station, DATE, 0).withBuffer(TWO_MINUTES).earliestArrivals("X", MORNING, NOON, 1).journey("Z"));
        assertArrayEquals(new EventGraph(station.runsFor(DATE), station.transfers(), TWO_MINUTES).incoming().neighbour(),
                graph.withBuffer(TWO_MINUTES).incoming().neighbour());
    }

    @Test
    void rejectsLimitsOutsideTheSupportedRange() {
        assertThrows(IllegalArgumentException.class, () -> router(station, -1));
        assertThrows(IllegalArgumentException.class, () -> router(station, 601));
        assertThrows(IllegalArgumentException.class, () -> new GraphRouter(station, DATE, 0).withBuffer(601));
        assertThrows(IllegalArgumentException.class, () -> router(station, 0).earliestArrivals("X", 0, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> router(station, 0).earliestArrivals("X", 0, 1, -1));
    }

    @Test
    void agreesWithTryingEveryJourneyOnRandomNetworks() {
        int withChanges = 0;
        int blocked = 0;
        for (int seed = 0; seed < 400; seed++) {
            Random random = new Random(seed);
            Map<String, Map<String, Integer>> walks = randomWalks(random);
            Timetable timetable = timetable(walks, randomTrips(random));
            int buffer = List.of(0, 60, 120, 600).get(random.nextInt(4));
            Checked router = router(timetable, buffer);
            BruteForceRouter reference = new BruteForceRouter(timetable.runsFor(DATE), (arrival, departure) -> {
                Integer walk = walks.getOrDefault(arrival, Map.of()).get(departure);
                return walk == null ? null : walk + buffer;
            });
            BruteForceRouter unrestricted = new BruteForceRouter(timetable.runsFor(DATE), (arrival, departure) -> 0);
            List<String> ids = timetable.stations().stream().map(each -> each.id()).toList();
            String start = ids.get(random.nextInt(ids.size()));

            for (int maxChanges = 0; maxChanges <= 3; maxChanges++) {
                String context = "seed " + seed + ", changes " + maxChanges + ", buffer " + buffer;
                Map<String, StationTime> arrivals = router.earliestArrivals(start, MORNING, NOON, maxChanges);
                assertEquals(reference.earliestArrivals(start, MORNING, NOON, maxChanges), summary(arrivals), context);
                assertEquals(reference.latestDepartures(ids, start, MORNING, NOON, maxChanges),
                        summary(router.latestDepartures(start, MORNING, NOON, maxChanges)), context);
                withChanges += (int) arrivals.values().stream().filter(time -> time.boardings() > 1).count();
                if (!summary(arrivals).equals(unrestricted.earliestArrivals(start, MORNING, NOON, maxChanges))) {
                    blocked++;
                }
            }
        }
        // Guards against rules that never matter.
        assertTrue(withChanges > 200 && blocked > 200, withChanges + " with changes, " + blocked + " affected by rules");
    }

    /** Values one second either side of five minutes test exact boundaries, as trains run every five minutes. */
    private static Map<String, Map<String, Integer>> randomWalks(Random random) {
        Map<String, Map<String, Integer>> walks = new HashMap<>();
        for (int s = 0; s < 5; s++) {
            for (int from = 1; from <= 3; from++) {
                for (int to = 1; to <= 3; to++) {
                    int walk = List.of(-1, 0, 180, 240, 299, 300, 301).get(random.nextInt(7));
                    if (walk >= 0) {
                        walks.computeIfAbsent("S" + s + "/" + from, id -> new HashMap<>()).put("S" + s + "/" + to, walk);
                    }
                }
            }
        }
        return walks;
    }

    private static Trip[] randomTrips(Random random) {
        Trip[] trips = new Trip[6 + random.nextInt(8)];
        for (int i = 0; i < trips.length; i++) {
            int time = MORNING + 300 * random.nextInt(20);
            String[] stops = new String[2 + random.nextInt(3)];
            for (int j = 0; j < stops.length; j++) {
                int departure = time + 300 * random.nextInt(2);
                stops[j] = "S" + random.nextInt(5) + "/" + (1 + random.nextInt(3)) + " " + ServiceTime.format(time) + " "
                        + ServiceTime.format(departure) + (random.nextInt(10) == 0 ? " no-board" : "")
                        + (random.nextInt(10) == 0 ? " no-alight" : "");
                time = departure + 300 * random.nextInt(4);
            }
            trips[i] = trip("T" + i, stops);
        }
        return trips;
    }

    private static Map<String, BruteForceRouter.Best> summary(Map<String, StationTime> times) {
        Map<String, BruteForceRouter.Best> summary = new HashMap<>();
        times.forEach((id, time) -> summary.put(id, time.summary()));
        return summary;
    }

    /** Whether both searches find a way from X to Z. They must always agree. */
    private static boolean canTravel(Timetable timetable, int buffer) {
        boolean forward = router(timetable, buffer).earliestArrivals("X", MORNING, NOON, 3).containsKey("Z");
        boolean backward = router(timetable, buffer).latestDepartures("Z", MORNING, NOON, 3).containsKey("X");
        assertEquals(forward, backward);
        return forward;
    }

    private static Checked router(Timetable timetable, int buffer) {
        return new Checked(timetable, DATE, buffer);
    }

    /** The train is the one arrived on or departed on, whichever the time refers to. */
    private static void assertTime(String time, int boardings, String tripId, StationTime actual) {
        assertEquals(time, ServiceTime.format(actual.time()));
        assertEquals(boardings, actual.boardings());
        assertEquals(tripId, actual.train().tripId());
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
