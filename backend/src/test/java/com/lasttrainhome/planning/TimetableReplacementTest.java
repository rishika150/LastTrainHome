package com.lasttrainhome.planning;

import static com.lasttrainhome.TestTimetables.DATE;
import static com.lasttrainhome.TestTimetables.timetable;
import static com.lasttrainhome.TestTimetables.trip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lasttrainhome.routing.Journey;
import com.lasttrainhome.transit.DatasetInfo;
import com.lasttrainhome.transit.DatasetSettings;
import com.lasttrainhome.transit.GtfsReader;
import com.lasttrainhome.transit.ImportException;
import com.lasttrainhome.transit.ServiceTime;
import com.lasttrainhome.transit.TimetableSnapshot;
import com.lasttrainhome.transit.TimetableStore;
import java.nio.file.Path;
import java.time.Instant;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Replaces the timetable while other threads use it. Latches and barriers hold each operation at a
 * known point, so the overlap happens every time. The timeout only stops a broken test from hanging.
 */
@Timeout(30)
class TimetableReplacementTest {

    private static final int REQUESTS = 6;

    private final TimetableSnapshot first = version("V1", 60);
    private final TimetableSnapshot second = version("V2", 90);
    private final TimetableStore<TimetableSnapshot> store = new TimetableStore<>();
    private final ExecutorService threads = Executors.newCachedThreadPool();

    @BeforeEach
    void startWithTheFirstVersion() {
        assertEquals(Optional.empty(), store.current());
        store.refresh(() -> first);
    }

    @AfterEach
    void stopThreads() {
        threads.shutdownNow();
    }

    @Test
    void aReplacementIsUsedByLaterRequests() {
        assertVersion("V1", 60, plan(current(), people()));

        assertSame(second, store.refresh(() -> second));
        assertSame(second, current());
        assertVersion("V2", 90, plan(current(), people()));
    }

    @Test
    void aFailedImportLeavesTheTimetableInUse() {
        GtfsReader reader = new GtfsReader(DatasetSettings.simulation("Sample", "Repository", 180));

        assertThrows(ImportException.class, () -> store.refresh(() -> reader.read(Path.of("missing.zip"))));
        assertThrows(NullPointerException.class, () -> store.refresh(() -> null));
        assertThrows(OutOfMemoryError.class, () -> store.refresh(() -> {
            throw new OutOfMemoryError("simulated");
        }));
        assertSame(first, current());

        store.refresh(() -> second);
        assertSame(second, current(), "a failure does not block the next refresh");
    }

    @Test
    void requestsKeepWorkingDuringAnImport() throws Exception {
        CountDownLatch importing = new CountDownLatch(1);
        CountDownLatch finishImport = new CountDownLatch(1);
        Future<TimetableSnapshot> refresh = threads.submit(() -> store.refresh(() -> {
            importing.countDown();
            await(finishImport);
            return second;
        }));

        await(importing);
        assertVersion("V1", 60, plan(current(), people()));
        finishImport.countDown();
        assertSame(second, refresh.get());
        assertVersion("V2", 90, plan(current(), people()));
    }

    /**
     * Stops every request partway through and replaces the timetable then. The request is stopped in
     * turn at each point where it reads the second person, so replacements happen in every phase.
     */
    @Test
    void runningRequestsFinishOnTheVersionTheyStartedWith() throws Exception {
        PausingList counter = new PausingList(people(), 0, () -> null);
        plan(first, counter);
        assertTrue(counter.reads >= 3, "read only " + counter.reads + " times");

        for (int pauseAt = 1; pauseAt <= counter.reads; pauseAt++) {
            TimetableSnapshot before = current();
            TimetableSnapshot after = before == first ? second : first;
            CyclicBarrier halfway = new CyclicBarrier(REQUESTS + 1);
            CyclicBarrier replaced = new CyclicBarrier(REQUESTS + 1);

            List<Future<MeetingResult>> requests = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                PausingList people = new PausingList(people(), pauseAt, () -> {
                    halfway.await();
                    replaced.await();
                    return null;
                });
                requests.add(threads.submit(() -> plan(current(), people)));
            }
            halfway.await();
            store.refresh(() -> after);
            replaced.await();

            for (Future<MeetingResult> request : requests) {
                assertVersion(before == first ? "V1" : "V2", before == first ? 60 : 90, request.get());
            }
            assertSame(after, current());
        }
    }

    /** The one refresh that starts cannot finish until all the others have been refused. */
    @Test
    void onlyOneOfManySimultaneousRefreshesRuns() throws Exception {
        CyclicBarrier start = new CyclicBarrier(REQUESTS);
        CountDownLatch refused = new CountDownLatch(REQUESTS - 1);
        List<Future<TimetableSnapshot>> refreshes = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            refreshes.add(threads.submit(() -> {
                start.await();
                try {
                    return store.refresh(() -> {
                        await(refused);
                        return second;
                    });
                } catch (IllegalStateException alreadyRunning) {
                    refused.countDown();
                    throw alreadyRunning;
                }
            }));
        }

        int succeeded = 0;
        for (Future<TimetableSnapshot> refresh : refreshes) {
            try {
                assertSame(second, refresh.get());
                succeeded++;
            } catch (ExecutionException failure) {
                assertEquals("A timetable refresh is already running", failure.getCause().getMessage());
            }
        }
        assertEquals(1, succeeded);
        store.refresh(() -> first);
        assertSame(first, current(), "refreshing works again afterwards");
    }

    @Test
    void anOlderImportCannotReplaceANewerOne() throws Exception {
        CountDownLatch olderStarted = new CountDownLatch(1);
        CountDownLatch finishOlder = new CountDownLatch(1);
        Future<TimetableSnapshot> older = threads.submit(() -> store.refresh(() -> {
            olderStarted.countDown();
            await(finishOlder);
            return first;
        }));
        await(olderStarted);

        // The newer refresh cannot overtake the older one, so it is refused and tried again afterwards.
        assertThrows(IllegalStateException.class, () -> store.refresh(() -> second));
        finishOlder.countDown();
        older.get();
        store.refresh(() -> second);
        assertSame(second, current());
    }

    @Test
    void aResultDoesNotKeepTheOldTimetableInMemory() {
        MeetingResult result = plan(first, people());

        assertTrue(contains(first, first.timetable()), "the search finds a timetable where there is one");
        assertTrue(Stream.of(first.timetable(), first).noneMatch(old -> contains(result, old)));
    }

    private TimetableSnapshot current() {
        return store.current().orElseThrow();
    }

    /** Both people travel, and every trip is named after its version. */
    private static TimetableSnapshot version(String name, int minutes) {
        int end = ServiceTime.parse("19:00:00") + minutes * 60;
        var timetable = timetable(
                trip(name + "-P-OUT", "X 18:30:00", "M 19:00:00"), trip(name + "-Q-OUT", "Y 18:40:00", "M 18:55:00"),
                trip(name + "-P-BACK", "M " + ServiceTime.format(end), "X 21:30:00"),
                trip(name + "-Q-BACK", "M " + ServiceTime.format(end + 60), "Y 21:30:00"));
        DatasetInfo dataset = new DatasetInfo(DatasetSettings.simulation(name, "Written in a test", 0),
                Optional.empty(), name, DATE, DATE, Instant.EPOCH, List.of());
        return new TimetableSnapshot(dataset, timetable);
    }

    private static List<Participant> people() {
        int from = ServiceTime.parse("18:00:00");
        int until = ServiceTime.parse("22:00:00");
        return List.of(new Participant("P", "X", "X", from, until, 1), new Participant("Q", "Y", "Y", from, until, 1));
    }

    private static MeetingResult plan(TimetableSnapshot snapshot, List<Participant> people) {
        return new MeetingPlanner(snapshot).findMeetings(DATE, people, 60, 0);
    }

    /** Checks the identity, the duration and every train, so any mixture of versions is noticed. */
    private static void assertVersion(String name, int minutes, MeetingResult result) {
        assertEquals(name, result.dataset().settings().label());
        Meeting meeting = result.meetings().getFirst();
        assertEquals(minutes * 60, meeting.durationSeconds());
        for (Itinerary itinerary : meeting.itineraries()) {
            for (Journey journey : List.of(itinerary.outbound(), itinerary.homeward())) {
                assertEquals(1, journey.rides().size());
                assertTrue(journey.rides().getFirst().tripId().startsWith(name), journey.toString());
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(20, TimeUnit.SECONDS), "the other thread did not arrive");
        } catch (InterruptedException stopped) {
            throw new IllegalStateException(stopped);
        }
    }

    /** Looks for an object by following the components of records and the elements of collections. */
    private static boolean contains(Object root, Object wanted) {
        if (root == wanted) {
            return true;
        }
        if (root instanceof Iterable<?> elements && !(root instanceof Path)) {
            for (Object element : elements) {
                if (contains(element, wanted)) {
                    return true;
                }
            }
        }
        if (root instanceof Optional<?> optional) {
            return optional.isPresent() && contains(optional.get(), wanted);
        }
        if (root instanceof Record) {
            return Stream.of(root.getClass().getRecordComponents()).anyMatch(component -> {
                try {
                    component.getAccessor().setAccessible(true);
                    return contains(component.getAccessor().invoke(root), wanted);
                } catch (ReflectiveOperationException problem) {
                    throw new AssertionError(problem);
                }
            });
        }
        return false;
    }

    /** Runs an action when the second element is read for a chosen time, counted from 1. */
    private static final class PausingList extends AbstractList<Participant> {

        private final List<Participant> people;
        private final int pauseAt;
        private final Callable<Void> pause;
        private int reads;

        PausingList(List<Participant> people, int pauseAt, Callable<Void> pause) {
            this.people = people;
            this.pauseAt = pauseAt;
            this.pause = pause;
        }

        @Override
        public Participant get(int index) {
            if (index == 1 && ++reads == pauseAt) {
                try {
                    pause.call();
                } catch (Exception problem) {
                    throw new IllegalStateException(problem);
                }
            }
            return people.get(index);
        }

        @Override
        public int size() {
            return people.size();
        }
    }
}
