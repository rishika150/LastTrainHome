package com.lasttrainhome.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Compares the router with a separate search for every station, on networks far larger than those
 * where every journey can be tried. It also shows that the measured strategies do the same thing.
 */
class PointToPointTest {

    @ParameterizedTest
    @EnumSource(Shape.class)
    void oneSearchFindsWhatASearchForEveryStationFinds(Shape shape) {
        int reached = 0;
        int unreachable = 0;
        for (int seed = 0; seed < 3; seed++) {
            TimetableSnapshot snapshot = new SyntheticNetwork(50, shape, seed).read();
            List<Station> stations = snapshot.timetable().stations();
            PointToPointRouter pointToPoint = new PointToPointRouter(snapshot.timetable(), SyntheticNetwork.DATE, 120);
            Random random = new Random(seed);
            for (int person = 0; person < 16; person++) {
                String place = stations.get(random.nextInt(stations.size())).id();
                int from = 17 * 3600 + 300 * random.nextInt(60);
                // Some windows reach the trains of the next morning.
                int until = from + 1800 + 300 * random.nextInt(60) + (person % 5 == 0 ? 8 * 3600 : 0);
                // The other router always has all trains, so this also checks that leaving some out changes nothing.
                GraphRouter router = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, 120, until);
                int maxChanges = person % 4;
                JourneySearch there = router.earliestArrivals(place, from, until, maxChanges);
                JourneySearch home = router.latestDepartures(place, from, until, maxChanges);
                for (Station station : stations) {
                    String context = "seed " + seed + ", person " + person + ", " + place + " and " + station.id();
                    int arrival = pointToPoint.earliestArrival(place, station.id(), from, until, maxChanges);
                    check(context, there, station, arrival, pointToPoint.changes());
                    int departure = pointToPoint.latestDeparture(station.id(), place, from, until, maxChanges);
                    check(context, home, station, departure, pointToPoint.changes());
                    reached += arrival == PointToPointRouter.UNREACHABLE ? 0 : 1;
                    unreachable += arrival == PointToPointRouter.UNREACHABLE ? 1 : 0;
                }
            }
        }
        assertTrue(reached > 300 && unreachable > 50, reached + " reached, " + unreachable + " unreachable");
    }

    private static void check(String context, JourneySearch search, Station station, int time, int changes) {
        assertEquals(time != PointToPointRouter.UNREACHABLE, search.reaches(station.id()), context);
        if (search.reaches(station.id())) {
            assertEquals(time, search.time(station.id()), context);
            assertEquals(changes, search.changes(station.id()), context);
            assertEquals(changes, search.journey(station.id()).changes().size(), context);
        }
    }
}
