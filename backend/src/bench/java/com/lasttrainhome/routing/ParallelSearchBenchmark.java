package com.lasttrainhome.routing;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * All searches for one group on a graph that is ready, by the calling thread or by a fixed number of
 * threads that all requests share. JMH's -t option sets how many requests run at once.
 */
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 4, time = 2)
@State(Scope.Benchmark)
public class ParallelSearchBenchmark {

    @Param({"300"})
    int stations;

    @Param({"2", "8"})
    int people;

    /** 0 searches one after the other, without other threads. */
    @Param({"0", "2", "4", "8"})
    int threads;

    private List<Callable<JourneySearch>> searches;
    private ExecutorService pool;

    @Setup
    public void prepare() {
        TimetableSnapshot snapshot = new SyntheticNetwork(stations, Shape.DENSE, 1).read();
        GraphRouter router = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
        searches = new ArrayList<>();
        for (Participant person : Workload.groups(snapshot, Scenario.EVENING, people, 2, 1).getFirst().people()) {
            searches.add(() -> router.earliestArrivals(
                    person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
            searches.add(() -> router.latestDepartures(
                    person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
        }
        pool = threads == 0 ? null : Executors.newFixedThreadPool(threads);
    }

    @TearDown
    public void stop() {
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    @Benchmark
    public List<JourneySearch> searchForGroup() throws Exception {
        List<JourneySearch> results = new ArrayList<>(searches.size());
        if (pool == null) {
            for (Callable<JourneySearch> search : searches) {
                results.add(search.call());
            }
        } else {
            for (Future<JourneySearch> result : pool.invokeAll(searches)) {
                results.add(result.get());
            }
        }
        return results;
    }
}
