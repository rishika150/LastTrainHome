package com.lasttrainhome;

import com.lasttrainhome.routing.Ride;
import com.lasttrainhome.transit.DatasetInfo;
import com.lasttrainhome.transit.DatasetSettings;
import com.lasttrainhome.transit.FeedInfo;
import com.lasttrainhome.transit.Route;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TimetableSnapshot;
import com.lasttrainhome.transit.TransferRules;
import com.lasttrainhome.transit.TransferRules.Walk;
import com.lasttrainhome.transit.Trip;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds small timetables for tests. Unless a test supplies its own services, trains run only on
 * {@link #DATE}, so missing one does not lead to the same train a day later.
 */
public final class TestTimetables {

    /** A Friday. */
    public static final LocalDate DATE = LocalDate.of(2027, 1, 15);

    private static final Route LINE = new Route("LINE", "Line", Optional.empty());

    private static final Service ONE_DAY =
            new Service("ONE-DAY", Set.of(DATE.getDayOfWeek()), DATE, DATE, Set.of(), Set.of());

    private TestTimetables() {
    }

    /** Creates a timetable whose stations are exactly those the trips visit. Changes take no time. */
    public static Timetable timetable(Trip... trips) {
        return timetable(List.of(ONE_DAY), trips);
    }

    public static Timetable timetable(List<Service> services, Trip... trips) {
        Map<String, Map<String, Integer>> walks = new HashMap<>();
        for (StopTime from : stops(trips)) {
            for (StopTime to : stops(trips)) {
                if (from.stationId().equals(to.stationId())) {
                    walks.computeIfAbsent(from.platformId(), id -> new HashMap<>()).put(to.platformId(), 0);
                }
            }
        }
        return timetable(services, walks, trips);
    }

    /** Uses only the given walking times, in seconds by arrival platform and then departure platform. */
    public static Timetable timetable(Map<String, Map<String, Integer>> walks, Trip... trips) {
        return timetable(List.of(ONE_DAY), walks, trips);
    }

    public static Timetable timetable(
            List<Service> services, Map<String, Map<String, Integer>> walks, Trip... trips) {
        List<Station> stations = stops(trips).stream()
                .map(StopTime::stationId)
                .distinct()
                .map(id -> new Station(id, id))
                .toList();
        Map<String, Map<String, Walk>> rules = new HashMap<>();
        walks.forEach((from, byPlatform) -> byPlatform.forEach((to, seconds) ->
                rules.computeIfAbsent(from, id -> new HashMap<>()).put(to, new Walk(seconds, false))));
        return new Timetable(stations, services, List.of(trips), new TransferRules(rules), FeedInfo.NONE);
    }

    /** A short form of a ride for comparisons, such as "T1 2027-01-15 X 10:00:00 Y 10:20:00". */
    public static String describe(Ride ride) {
        return describe(ride.tripId(), ride.serviceDate(), ride.boarding().stationId(), ride.boarding().departure(),
                ride.alighting().stationId(), ride.alighting().arrival());
    }

    public static String describe(String tripId, LocalDate serviceDate, String from, int departure, String to, int arrival) {
        return String.join(" ", tripId, serviceDate.toString(),
                from, ServiceTime.format(departure), to, ServiceTime.format(arrival));
    }

    /** Gives a timetable an identity, for tests that do not import one. */
    public static TimetableSnapshot snapshot(Timetable timetable) {
        DatasetInfo dataset = new DatasetInfo(DatasetSettings.simulation("Test", "Written in a test", 0),
                Optional.empty(), "none", timetable.coveredFrom(), timetable.coveredUntil(), Instant.EPOCH, List.of());
        return new TimetableSnapshot(dataset, timetable);
    }

    private static List<StopTime> stops(Trip... trips) {
        return Arrays.stream(trips).flatMap(trip -> trip.stopTimes().stream()).toList();
    }

    /**
     * Each stop is written "STATION 18:05:00", or "STATION 18:05:00 18:06:00" when the train waits.
     * "STATION/2" names a platform, and the words no-board or no-alight may follow the times.
     */
    public static Trip trip(String id, String... stops) {
        return tripOn(ONE_DAY.id(), id, stops);
    }

    public static Trip tripOn(String serviceId, String id, String... stops) {
        return new Trip(id, LINE, serviceId, Arrays.stream(stops).map(TestTimetables::stop).toList());
    }

    private static StopTime stop(String text) {
        List<String> parts = new ArrayList<>(List.of(text.split(" ")));
        boolean canBoard = !parts.remove("no-board");
        boolean canAlight = !parts.remove("no-alight");
        return new StopTime(parts.getFirst().split("/")[0], parts.getFirst(),
                ServiceTime.parse(parts.get(1)), ServiceTime.parse(parts.getLast()), canBoard, canAlight);
    }
}
