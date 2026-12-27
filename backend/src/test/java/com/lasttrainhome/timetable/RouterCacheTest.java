package com.lasttrainhome.timetable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.github.benmanes.caffeine.cache.stats.ConcurrentStatsCounter;
import com.lasttrainhome.TestTimetables;
import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.MeetingResult.Outcome;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.routing.Router;
import com.lasttrainhome.transit.DatasetSettings.Mode;
import com.lasttrainhome.transit.Service;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TimetableSnapshot;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

@Timeout(60)
class RouterCacheTest {

    private static final TimetableSnapshot NETWORK = new SyntheticNetwork(50, Shape.DENSE, 1).read();
    private static final LocalDate DATE = SyntheticNetwork.DATE;
    private static final int HOUR = 3600;

    private final ConcurrentStatsCounter graphs = new ConcurrentStatsCounter();
    private final ConcurrentStatsCounter searches = new ConcurrentStatsCounter();

    private static RouterCacheProperties limits(int megabytes, DataSize searchesPerGraph) {
        return new RouterCacheProperties(DataSize.ofMegabytes(megabytes), searchesPerGraph, Duration.ofMinutes(10));
    }

    private RouterCache cache(RouterCacheProperties limits) {
        return new RouterCache(NETWORK.timetable(), limits, graphs, searches);
    }

    /** Graphs are shared up to 04:00, so a deadline at exactly that time uses the very end of one. */
    @Test
    void aCachedGraphIncludesItsLastSecond() {
        Service daily = new Service("D", EnumSet.allOf(DayOfWeek.class), DATE.minusDays(5), DATE.plusDays(5), Set.of(), Set.of());
        Timetable timetable = TestTimetables.timetable(List.of(daily), TestTimetables.tripOn("D", "T", "A 04:00:00", "B 04:00:00"));
        RouterCache cache = new RouterCache(timetable, limits(32, DataSize.ofKilobytes(60)), graphs, searches);
        for (int end : new int[] {28 * HOUR, 28 * HOUR + 1}) {
            Router router = cache.routerFor(DATE, 0, end);
            assertEquals(28 * HOUR, router.earliestArrivals("A", 20 * HOUR, 28 * HOUR, 0).time("B"));
            assertEquals(28 * HOUR, router.latestDepartures("B", 20 * HOUR, 28 * HOUR, 0).time("A"));
        }
    }

    /**
     * Values come from short lists, so that requests often differ in only one of them. If the cache
     * ignored any, a result would be reused for a request where it is wrong.
     */
    @Test
    void cachedPlansAreEqualToThoseCalculatedAgain() {
        // Room for about three graphs and a few searches on each, so that both also have to be replaced.
        MeetingPlanner cached = new MeetingPlanner(NETWORK, cache(limits(32, DataSize.ofKilobytes(60))));
        MeetingPlanner uncached = new MeetingPlanner(NETWORK);
        List<Station> places = NETWORK.timetable().stations().subList(10, 14);
        Random random = new Random(1);
        Map<Outcome, Integer> outcomes = new HashMap<>();
        for (int request = 0; request < 250; request++) {
            List<Participant> people = new ArrayList<>();
            for (int i = 0; i < 2 + random.nextInt(2); i++) {
                people.add(new Participant("P" + i, places.get(random.nextInt(4)).id(), places.get(random.nextInt(4)).id(),
                        (18 + random.nextInt(2)) * HOUR, List.of(22, 25, 29).get(random.nextInt(3)) * HOUR, random.nextInt(3)));
            }
            LocalDate date = DATE.plusDays(random.nextInt(3));
            int minimum = random.nextInt(3) == 0 ? 5 * HOUR : HOUR;
            int buffer = 60 * random.nextInt(3);
            MeetingResult expected = uncached.findMeetings(date, people, minimum, buffer);
            assertEquals(expected, cached.findMeetings(date, people, minimum, buffer), "request " + request);
            outcomes.merge(expected.outcome(), 1, Integer::sum);
        }
        assertTrue(outcomes.get(Outcome.FOUND) > 30 && outcomes.get(Outcome.TOO_SHORT) > 10, outcomes.toString());
        // Otherwise this would compare nothing.
        for (CacheStats statistics : List.of(graphs.snapshot(), searches.snapshot())) {
            assertTrue(statistics.hitCount() > 30 && statistics.evictionCount() > 10, statistics.toString());
        }
    }

    @Test
    void groupsShareSearchesButKeepTheirOwnNames() {
        MeetingPlanner planner = new MeetingPlanner(NETWORK, cache(limits(64, DataSize.ofMegabytes(4))));
        MeetingResult first = planner.findMeetings(DATE, people("Asha", "Bilal"), HOUR, 120);
        MeetingResult second = planner.findMeetings(DATE, people("Chitra", "Dev"), HOUR, 120);

        assertEquals(1, graphs.snapshot().missCount());
        assertEquals(4, searches.snapshot().missCount());
        assertEquals(4, searches.snapshot().hitCount());
        assertEquals(first.meetings().getFirst().start(), second.meetings().getFirst().start());
        assertTrue(second.toString().contains("Chitra"));
        assertTrue(!second.toString().contains("Asha") && !second.toString().contains("Bilal"), second.toString());
    }

    @Test
    void staysWithinItsLimit() {
        RouterCache cache = cache(limits(32, DataSize.ofMegabytes(1)));
        for (int day = 0; day < 12; day++) {
            cache.routerFor(DATE.plusDays(day), 120, 22 * HOUR).earliestArrivals("S001", 18 * HOUR, 22 * HOUR, 2);
        }
        // A graph of this network takes about four megabytes with a reserve of one for searches, so all twelve would need about sixty.
        assertTrue(cache.estimatedBytes() > 0);
        eventually(() -> cache.estimatedBytes() <= DataSize.ofMegabytes(32).toBytes());
        assertTrue(graphs.snapshot().evictionCount() >= 5, graphs.snapshot().toString());
    }

    @Test
    void simultaneousRequestsForTheSameGraphBuildItOnce() throws Exception {
        MeetingPlanner planner = new MeetingPlanner(NETWORK, cache(limits(64, DataSize.ofMegabytes(4))));
        int requests = 6;
        CyclicBarrier start = new CyclicBarrier(requests);
        try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            Callable<MeetingResult> request = () -> {
                start.await();
                return planner.findMeetings(DATE, people("Asha", "Bilal"), HOUR, 120);
            };
            List<Future<MeetingResult>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(threads.submit(request));
            }
            MeetingResult expected = new MeetingPlanner(NETWORK).findMeetings(DATE, people("Asha", "Bilal"), HOUR, 120);
            for (Future<MeetingResult> result : results) {
                assertEquals(expected, result.get());
            }
        }
        assertEquals(1, graphs.snapshot().missCount());
        assertEquals(4, searches.snapshot().missCount());
    }

    @Test
    void aFailedSearchIsNotKept() {
        RouterCache cache = cache(limits(64, DataSize.ofMegabytes(4)));
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThrows(IllegalArgumentException.class,
                    () -> cache.routerFor(DATE, 120, 22 * HOUR).earliestArrivals("NOWHERE", 0, HOUR, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> cache.routerFor(DATE, -1, 22 * HOUR));
    }

    @Test
    void aNewTimetableStartsWithAnEmptyCacheAndReleasesTheOldOne(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("timetable.zip");
        Path fixtures = Path.of("..", "fixtures");
        Files.copy(fixtures.resolve("park-lake.zip"), file);
        Timetables timetables = new Timetables(
                new TimetableProperties(file.toString(), Mode.SIMULATION, "Test", "Fixture", null, null, 0),
                limits(64, DataSize.ofMegabytes(4)), new SimpleMeterRegistry());

        assertEquals(90, parkMinutes(timetables.active().planner()));
        ActiveTimetable running = timetables.active();
        WeakReference<Object> oldRouter = new WeakReference<>(running.cache().routerFor(LocalDate.of(2027, 1, 15), 0, 22 * HOUR));
        assertNotNull(oldRouter.get());

        Files.copy(fixtures.resolve("park-lake-ninth-trip.zip"), file, StandardCopyOption.REPLACE_EXISTING);
        timetables.refresh();

        // A's deadline allows the ninth trip, which only the new timetable has.
        assertEquals(100, parkMinutes(timetables.active().planner()));
        assertEquals(90, parkMinutes(running.planner()), "a request that is still running keeps its own timetable");
        assertNotEquals(running.snapshot().dataset().version(), timetables.current().dataset().version());
        assertSame(timetables.active().snapshot(), timetables.current());

        running = null;
        eventually(() -> {
            System.gc();
            return oldRouter.get() == null;
        });
        assertNull(oldRouter.get());
    }

    private static int parkMinutes(MeetingPlanner planner) {
        List<Participant> people = List.of(
                new Participant("A", "WEST", "NORTH", 18 * HOUR, 20 * HOUR + 50 * 60, 0),
                new Participant("B", "EAST", "SOUTH", 18 * HOUR + 600, 21 * HOUR, 0));
        return planner.findMeetings(LocalDate.of(2027, 1, 15), people, HOUR, 0).meetings().getFirst().durationSeconds() / 60;
    }

    private static List<Participant> people(String first, String second) {
        return List.of(new Participant(first, "S010", "S010", 18 * HOUR, 23 * HOUR, 2),
                new Participant(second, "S020", "S020", 18 * HOUR, 23 * HOUR, 2));
    }

    /** Caffeine removes entries, and the JVM collects garbage, a little later than asked. */
    private static void eventually(BooleanSupplier condition) {
        for (int attempt = 0; attempt < 200 && !condition.getAsBoolean(); attempt++) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException stopped) {
                throw new IllegalStateException(stopped);
            }
        }
        assertTrue(condition.getAsBoolean());
    }
}
