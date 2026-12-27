package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.routing.StationTime.Checked;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GraphRouterTest {

    private static final int MORNING = at("09:00:00");
    private static final int NOON = at("12:00:00");

    /** The express leaves M after the local but reaches Z before it. */
    private final Timetable overtaking = timetable(
            trip("LOCAL", "X 10:00:00", "M 10:20:00 10:21:00", "Z 10:50:00"),
            trip("EXPRESS", "M 10:25:00", "Z 10:40:00"));

    @Test
    void changesToAnExpressThatOvertakes() {
        Map<String, StationTime> arrivals = router(overtaking).earliestArrivals("X", at("09:55:00"), NOON, 1);

        assertTime("10:20:00", 1, "LOCAL", arrivals.get("M"));
        assertTime("10:40:00", 2, "EXPRESS", arrivals.get("Z"));
    }

    @Test
    void keepsTheLaterTrainWhenNoChangeIsAllowed() {
        assertTime("10:50:00", 1, "LOCAL", router(overtaking).earliestArrivals("X", at("09:55:00"), NOON, 0).get("Z"));
    }

    @Test
    void searchesBackwardsFromTheDeadline() {
        Map<String, StationTime> departures = router(overtaking).latestDepartures("Z", MORNING, at("10:45:00"), 1);

        assertTime("10:25:00", 1, "EXPRESS", departures.get("M"));
        assertTime("10:00:00", 2, "LOCAL", departures.get("X"));
        assertFalse(router(overtaking).latestDepartures("Z", MORNING, at("10:45:00"), 0).containsKey("X"));
    }

    @Test
    void stayingOnOneTrainCountsOneBoarding() {
        Timetable line = timetable(trip("T", "A 10:00:00", "B 10:10:00 10:15:00", "C 10:20:00", "D 10:30:00"));

        assertTime("10:30:00", 1, "T", router(line).earliestArrivals("A", MORNING, NOON, 3).get("D"));
        assertTime("10:00:00", 1, "T", router(line).latestDepartures("D", MORNING, NOON, 3).get("A"));
    }

    @Test
    void aConnectionWorksAtTheSameMomentButNotOneSecondLate() {
        Trip onward = trip("T2", "M 10:20:00", "Z 10:30:00");
        Timetable exact = timetable(trip("T1", "X 10:00:00", "M 10:20:00"), onward);
        Timetable late = timetable(trip("T1", "X 10:00:00", "M 10:20:01"), onward);

        assertTime("10:30:00", 2, "T2", router(exact).earliestArrivals("X", MORNING, NOON, 1).get("Z"));
        assertTime("10:00:00", 2, "T1", router(exact).latestDepartures("Z", MORNING, NOON, 1).get("X"));
        assertFalse(router(late).earliestArrivals("X", MORNING, NOON, 1).containsKey("Z"));
        assertFalse(router(late).latestDepartures("Z", MORNING, NOON, 1).containsKey("X"));
    }

    @Test
    void windowEdgesAreIncluded() {
        Timetable single = timetable(trip("T", "X 10:00:00", "Z 10:30:00"));

        assertTrue(router(single).earliestArrivals("X", at("10:00:00"), at("10:30:00"), 0).containsKey("Z"));
        assertTrue(router(single).latestDepartures("Z", at("10:00:00"), at("10:30:00"), 0).containsKey("X"));
        assertFalse(router(single).earliestArrivals("X", at("10:00:01"), at("10:30:00"), 0).containsKey("Z"));
        assertFalse(router(single).latestDepartures("Z", at("10:00:01"), at("10:30:00"), 0).containsKey("X"));
        assertFalse(router(single).earliestArrivals("X", at("10:00:00"), at("10:29:59"), 0).containsKey("Z"));
    }

    @Test
    void hopsThatTakeNoTimeDoNotTrapTheSearch() {
        Timetable circle = timetable(
                trip("T1", "X 10:00:00", "Y 10:00:00"),
                trip("T2", "Y 10:00:00", "X 10:00:00"),
                trip("T3", "Y 10:00:00", "Z 10:05:00"));

        assertTime("10:05:00", 2, "T3", router(circle).earliestArrivals("X", MORNING, NOON, 3).get("Z"));
        assertTime("10:00:00", 2, "T1", router(circle).latestDepartures("Z", MORNING, NOON, 3).get("X"));
    }

    @Test
    void equalArrivalsPreferFewerTrains() {
        Timetable timetable = timetable(
                trip("A1", "X 10:00:00", "M 10:10:00"), trip("A2", "M 10:15:00", "Z 10:30:00"),
                trip("DIRECT", "X 10:00:00", "Z 10:30:00"));

        assertTime("10:30:00", 1, "DIRECT", router(timetable).earliestArrivals("X", MORNING, NOON, 3).get("Z"));
        assertTime("10:00:00", 1, "DIRECT", router(timetable).latestDepartures("Z", MORNING, NOON, 3).get("X"));
    }

    @Test
    void remainingTiesAreDecidedByTripId() {
        Timetable timetable = timetable(
                trip("T2", "X 10:00:00", "Z 10:30:00"), trip("T1", "X 10:00:00", "Z 10:30:00"));

        assertTime("10:30:00", 1, "T1", router(timetable).earliestArrivals("X", MORNING, NOON, 0).get("Z"));
        assertTime("10:00:00", 1, "T1", router(timetable).latestDepartures("Z", MORNING, NOON, 0).get("X"));
    }

    @Test
    void unreachableStationsAreAbsentAndUnknownOnesAreErrors() {
        Timetable apart = timetable(trip("T1", "X 10:00:00", "Y 10:10:00"), trip("T2", "P 10:00:00", "Q 10:10:00"));

        assertEquals(Set.of("X", "Y"), router(apart).earliestArrivals("X", MORNING, NOON, 3).keySet());
        assertEquals(Set.of("P", "Q"), router(apart).latestDepartures("Q", MORNING, NOON, 3).keySet());
        assertEquals(Set.of("Y"), router(apart).earliestArrivals("Y", MORNING, NOON, 3).keySet());
        assertThrows(IllegalArgumentException.class, () -> router(apart).earliestArrivals("NOWHERE", 0, 1, 0));
    }

    @Test
    void lateTrainsKeepTheirOwnServiceDateAcrossAChange() {
        Service friday = new Service("FRI", Set.of(DATE.getDayOfWeek()), DATE, DATE, Set.of(), Set.of());
        Service saturday = new Service("SAT", Set.of(DATE.plusDays(1).getDayOfWeek()),
                DATE.plusDays(1), DATE.plusDays(1), Set.of(), Set.of());
        Timetable night = timetable(List.of(friday, saturday),
                tripOn("FRI", "NIGHT", "X 24:50:00", "M 25:10:00"), tripOn("SAT", "DAWN", "M 01:15:00", "Z 01:30:00"));
        LocalDate travelDate = DATE.plusDays(1);
        Checked router = new Checked(night, travelDate, 0);

        assertEquals(DATE, router.earliestArrivals("X", 0, at("02:00:00"), 1).get("M").train().serviceDate());
        StationTime arrival = router.earliestArrivals("X", 0, at("02:00:00"), 1).get("Z");
        assertTime("01:30:00", 2, "DAWN", arrival);
        assertEquals(travelDate, arrival.train().serviceDate());
        assertEquals(DATE, router.latestDepartures("Z", 0, at("02:00:00"), 1).get("X").train().serviceDate());
    }

    @Test
    void edgesGrowInLineWithTrainsAtABusyStation() {
        List<Trip> trips = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            trips.add(trip("IN-" + i, "X-" + i + " 10:00:00", "HUB 10:30:00"));
            trips.add(trip("OUT-" + i, "HUB 10:30:00", "Y-" + i + " 11:00:00"));
        }
        EventGraph graph = graph(timetable(trips.toArray(Trip[]::new)));

        assertEquals(800, graph.times().length);
        // 400 board, 200 change and 199 wait edges. Pairing every connection would need 40,000.
        assertEquals(799, graph.outgoing().neighbour().length);
        assertEquals(799, graph.incoming().neighbour().length);
    }

    @Test
    void theFewestStopsCanArriveLater() {
        Timetable timetable = timetable(
                trip("SLOW", "X 10:00:00", "Z 11:00:00"),
                trip("FAST", "X 10:00:00", "M 10:15:00 10:16:00", "Z 10:30:00"));

        assertEquals(List.of("X", "Z"), fewestStops(timetable, "X", "Z"));
        assertTime("10:30:00", 1, "FAST", router(timetable).earliestArrivals("X", MORNING, NOON, 0).get("Z"));
    }

    @Test
    void agreesWithTryingEveryJourneyOnRandomNetworks() {
        int journeys = 0;
        int withChanges = 0;
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            Timetable timetable = randomTimetable(random);
            List<String> ids = timetable.stations().stream().map(station -> station.id()).toList();
            Checked router = router(timetable);
            BruteForceRouter reference = new BruteForceRouter(timetable.runsFor(DATE), (arrival, departure) -> 0);
            String station = ids.get(random.nextInt(ids.size()));
            int from = MORNING + 300 * random.nextInt(12);
            int until = from + 300 * random.nextInt(36);

            for (int maxChanges = 0; maxChanges <= 3; maxChanges++) {
                String context = "seed " + seed + ", changes " + maxChanges;
                Map<String, StationTime> arrivals = router.earliestArrivals(station, from, until, maxChanges);
                assertEquals(reference.earliestArrivals(station, from, until, maxChanges), summary(arrivals), context);
                assertEquals(reference.latestDepartures(ids, station, from, until, maxChanges),
                        summary(router.latestDepartures(station, from, until, maxChanges)), context);
                journeys += arrivals.size() - 1;
                withChanges += (int) arrivals.values().stream().filter(time -> time.boardings() > 1).count();
            }
        }
        // Guards against the networks becoming too sparse to test anything.
        assertTrue(journeys > 1000 && withChanges > 200, journeys + " journeys, " + withChanges + " with changes");
    }

    @Test
    void withoutChangesItAgreesWithTheDirectRouter() {
        for (int seed = 0; seed < 100; seed++) {
            Timetable timetable = randomTimetable(new Random(seed));
            String station = timetable.stations().getFirst().id();
            Map<String, Integer> direct = new HashMap<>();
            new DirectRouter(timetable, DATE).earliestArrivals(station, MORNING)
                    .forEach((id, journey) -> direct.put(id, journey.arrival()));
            Map<String, Integer> graph = new HashMap<>();
            router(timetable).earliestArrivals(station, MORNING, at("48:00:00"), 0)
                    .forEach((id, time) -> graph.put(id, time.time()));
            assertEquals(direct, graph, "seed " + seed);
        }
    }

    /** Five-minute steps and hops that may take no time make equal-time events common. */
    private static Timetable randomTimetable(Random random) {
        int stationCount = 3 + random.nextInt(4);
        Trip[] trips = new Trip[4 + random.nextInt(8)];
        for (int i = 0; i < trips.length; i++) {
            int time = MORNING + 300 * random.nextInt(24);
            String[] stops = new String[2 + random.nextInt(3)];
            for (int j = 0; j < stops.length; j++) {
                int departure = time + 300 * random.nextInt(2);
                stops[j] = "S" + random.nextInt(stationCount) + " " + ServiceTime.format(time) + " "
                        + ServiceTime.format(departure);
                time = departure + 300 * random.nextInt(5);
            }
            trips[i] = trip("T" + i, stops);
        }
        return timetable(trips);
    }

    private static Map<String, BruteForceRouter.Best> summary(Map<String, StationTime> times) {
        Map<String, BruteForceRouter.Best> summary = new HashMap<>();
        times.forEach((id, time) -> summary.put(id, time.summary()));
        return summary;
    }

    /** An ordinary breadth-first search that counts stops and ignores time. */
    private static List<String> fewestStops(Timetable timetable, String from, String to) {
        Queue<List<String>> paths = new ArrayDeque<>(List.of(List.of(from)));
        while (!paths.isEmpty()) {
            List<String> path = paths.remove();
            if (path.getLast().equals(to)) {
                return path;
            }
            for (Trip trip : timetable.trips()) {
                for (int i = 0; i + 1 < trip.stopTimes().size(); i++) {
                    String next = trip.stopTimes().get(i + 1).stationId();
                    if (trip.stopTimes().get(i).stationId().equals(path.getLast()) && !path.contains(next)) {
                        List<String> longer = new ArrayList<>(path);
                        longer.add(next);
                        paths.add(longer);
                    }
                }
            }
        }
        return List.of();
    }

    private static Checked router(Timetable timetable) {
        return new Checked(timetable, DATE, 0);
    }

    private static EventGraph graph(Timetable timetable) {
        return new EventGraph(timetable.runsFor(DATE), timetable.transfers(), 0);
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
