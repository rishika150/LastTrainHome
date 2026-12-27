package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.routing.StationTime.Checked;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.Trip;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A graph leaves out trains that start too late to be used. That must never change an answer, also
 * not for a feed in which a train reaches its next stop in the same second.
 */
class GraphCutoffTest {

    private static final LocalDate FIRST = LocalDate.of(2027, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2027, 12, 31);
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);
    private static final Service DAILY = new Service("D", EnumSet.allOf(DayOfWeek.class), FIRST, LAST, Set.of(), Set.of());

    @Test
    void aRideInTheSecondOfTheDeadlineIsKept() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("D", "T", "A 01:00:00", "B 01:00:00"));
        for (int day = 0; day <= 1; day++) {
            int one = at("01:00:00") + day * Timetable.SECONDS_PER_DAY;
            for (int latest : new int[] {one, one + 1}) {
                GraphRouter router = new GraphRouter(timetable, DATE, 0, latest);
                assertEquals(one, router.earliestArrivals("A", one, one, 0).time("B"), "latest " + latest);
                assertEquals(one, router.latestDepartures("B", one, one, 0).time("A"), "latest " + latest);
                assertFalse(router.earliestArrivals("A", one - 60, one - 1, 0).reaches("B"));
            }
        }
    }

    @Test
    void aChangeInTheSecondOfTheDeadlineIsKept() {
        Timetable timetable = timetable(List.of(DAILY), tripOn("D", "IN", "X 00:50:00", "A 01:00:00"),
                tripOn("D", "NEXT", "A 01:00:00", "B 01:00:00"), tripOn("D", "AGAIN", "A 01:00:00", "B 01:00:00"));
        int one = at("01:00:00");
        GraphRouter router = new GraphRouter(timetable, DATE, 0, one);

        Journey journey = router.earliestArrivals("X", 0, one, 1).journey("B");
        assertEquals(2, journey.rides().size());
        assertEquals(at("00:50:00"), router.latestDepartures("B", 0, one, 1).time("X"));
        assertTrue(router.afterMissing(journey, 0, one, 1).isPresent(), "the other train leaves in the same second");
        assertFalse(new GraphRouter(timetable, DATE, 1, one).earliestArrivals("X", 0, one, 1).reaches("B"), "no time for a buffer");
    }

    /** What runs on a date without a timetable is unknown, and such a ride at midnight could be part of it. */
    @Test
    void aWindowTouchesAnotherDateOnlyWhereARideCouldHappen() {
        Timetable ordinary = timetable(List.of(DAILY), tripOn("D", "T", "A 00:00:00", "B 00:10:00", "C 24:10:00"));
        assertTrue(ordinary.coversWindow(LAST, at("20:00:00"), at("24:00:00")));
        assertTrue(ordinary.coversWindow(FIRST, at("00:10:00"), at("02:00:00")));

        Timetable instant = timetable(List.of(DAILY),
                tripOn("D", "T", "A 00:00:00", "B 00:00:00"), tripOn("D", "N", "A 24:00:00", "B 24:10:00", "C 24:10:00"));
        assertFalse(instant.coversWindow(LAST, at("20:00:00"), at("24:00:00")));
        assertTrue(instant.coversWindow(LAST, at("20:00:00"), at("23:59:59")));
        assertFalse(instant.coversWindow(FIRST, at("00:10:00"), at("02:00:00")));
        assertTrue(instant.coversWindow(FIRST, at("00:10:01"), at("02:00:00")));
    }

    @Test
    void aSmallerGraphNeverChangesAnAnswer() {
        int reachedAtTheEnd = 0;
        int fallbacks = 0;
        for (int seed = 0; seed < 400; seed++) {
            Random random = new Random(seed);
            Timetable timetable = randomNight(random);
            List<String> ids = timetable.stations().stream().map(Station::id).toList();
            String station = ids.get(random.nextInt(ids.size()));
            int from = at("23:00:00") + 300 * random.nextInt(18);
            int until = from + 300 * random.nextInt(18);
            int buffer = 60 * random.nextInt(2);
            BruteForceRouter reference = new BruteForceRouter(timetable.runsFor(DATE), (arrival, departure) -> buffer);
            Checked whole = new Checked(timetable, DATE, buffer);
            Checked cut = new Checked(timetable, DATE, buffer, new GraphRouter(timetable, DATE, buffer, until));
            for (int changes = 0; changes <= 2; changes++) {
                String context = "seed " + seed + ", changes " + changes;
                Map<String, StationTime> there = cut.earliestArrivals(station, from, until, changes);
                Map<String, StationTime> back = cut.latestDepartures(station, from, until, changes);
                assertEquals(reference.earliestArrivals(station, from, until, changes), summary(there), context);
                assertEquals(reference.latestDepartures(ids, station, from, until, changes), summary(back), context);
                assertEquals(summary(whole.earliestArrivals(station, from, until, changes)), summary(there), context);
                assertEquals(summary(whole.latestDepartures(station, from, until, changes)), summary(back), context);
                for (StationTime time : back.values()) {
                    if (time.journey().rides().size() > 1) {
                        Optional<Journey> fallback = cut.router().afterMissing(time.journey(), 0, until, changes);
                        assertEquals(whole.router().afterMissing(time.journey(), 0, until, changes).map(Journey::arrival),
                                fallback.map(Journey::arrival), context);
                        fallbacks += fallback.isPresent() ? 1 : 0;
                    }
                }
                reachedAtTheEnd += (int) there.values().stream().filter(time -> !time.journey().rides().isEmpty()
                        && time.journey().rides().getLast().boarding().departure() == until).count();
            }
        }
        assertTrue(reachedAtTheEnd > 50 && fallbacks > 20, reachedAtTheEnd + " at the end, " + fallbacks + " fallbacks");
    }

    /** Every date has trains from 23:00 until two hours after midnight. Half of the hops take no time. */
    private static Timetable randomNight(Random random) {
        Trip[] trips = new Trip[8 + random.nextInt(8)];
        for (int i = 0; i < trips.length; i++) {
            int time = random.nextBoolean() ? 300 * random.nextInt(18) : at("23:00:00") + 300 * random.nextInt(24);
            String[] stops = new String[2 + random.nextInt(2)];
            for (int j = 0; j < stops.length; j++) {
                stops[j] = "S" + random.nextInt(4) + " " + ServiceTime.format(time);
                time += random.nextBoolean() ? 0 : 300 * (1 + random.nextInt(3));
            }
            trips[i] = tripOn("D", "T" + i, stops);
        }
        return timetable(List.of(DAILY), trips);
    }

    private static Map<String, BruteForceRouter.Best> summary(Map<String, StationTime> times) {
        Map<String, BruteForceRouter.Best> summary = new HashMap<>();
        times.forEach((id, time) -> summary.put(id, time.summary()));
        return summary;
    }

    private static int at(String time) {
        return ServiceTime.parse(time);
    }
}
