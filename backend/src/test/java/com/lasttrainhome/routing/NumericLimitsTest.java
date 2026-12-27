package com.lasttrainhome.routing;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static com.lasttrainhome.TestTimetables.tripOn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.transit.DatasetSettings;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TransferRules.Walk;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The search packs times into a few bits, so the largest values that can occur have to fit. */
class NumericLimitsTest {

    private static final int HOUR = 3600;

    @Test
    void findsJourneysAtTheVeryEndOfTheLongestWindow() {
        Service today = new Service("TODAY", Set.of(DATE.getDayOfWeek()), DATE, DATE, Set.of(), Set.of());
        Service tomorrow = new Service("TOMORROW", Set.of(DATE.plusDays(1).getDayOfWeek()), DATE.plusDays(1), DATE.plusDays(1), Set.of(), Set.of());
        Timetable days = timetable(List.of(today, tomorrow),
                tripOn("TODAY", "FIRST", "X 00:00:00", "M 00:10:00"),
                tripOn("TOMORROW", "LAST", "M 23:40:00", "Z 23:59:59"), tripOn("TOMORROW", "LATER", "M 23:41:00", "Y 23:59:59"));
        GraphRouter router = new GraphRouter(days, DATE, 0);

        JourneySearch there = router.earliestArrivals("X", 0, 48 * HOUR, 1);
        assertEquals(48 * HOUR - 1, there.time("Z"));
        assertEquals(48 * HOUR - 1, there.time("Y"));
        assertEquals(10 * 60, there.time("M"));
        JourneySearch back = router.latestDepartures("Z", 0, 48 * HOUR, 1);
        assertEquals(0, back.time("X"));
        assertEquals(47 * HOUR + 40 * 60, back.time("M"));
        assertThrows(IllegalArgumentException.class, () -> router.earliestArrivals("X", 0, 48 * HOUR + 1, 1));
    }

    /** With too few bits for the time, the arrival after 36 hours would have been taken for the earlier one. */
    @Test
    void anArrivalAfterManyHoursIsNotTakenForAnEarlierOne() {
        GraphRouter router = new GraphRouter(timetable(
                trip("SLOW", "X 01:00:00", "Z 37:00:00"), trip("FAST", "X 02:00:00", "Z 35:00:00")), DATE, 0);
        assertEquals(35 * HOUR, router.earliestArrivals("X", 0, 48 * HOUR, 1).time("Z"));
        assertEquals(2 * HOUR, router.latestDepartures("Z", 0, 48 * HOUR, 1).time("X"));
    }

    @Test
    void aWalkThatWouldOverflowIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Walk(Integer.MAX_VALUE, false));
        assertThrows(IllegalArgumentException.class, () -> new Walk(-1, false));
        assertThrows(IllegalArgumentException.class, () -> DatasetSettings.simulation("Test", "Test", 3601));

        // The longest one that a feed can state. The next train then leaves too early for it.
        Timetable station = timetable(Map.of("M", Map.of("M", 99_999)),
                trip("T1", "X 10:00:00", "M 10:10:00"), trip("T2", "M 10:20:00", "Z 10:30:00"));
        JourneySearch search = new GraphRouter(station, DATE, 600).earliestArrivals("X", 9 * HOUR, 20 * HOUR, 3);
        assertTrue(search.reaches("M"));
        assertFalse(search.reaches("Z"));
    }
}
