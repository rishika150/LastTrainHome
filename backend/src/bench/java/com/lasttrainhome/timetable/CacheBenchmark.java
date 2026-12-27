package com.lasttrainhome.timetable;

import com.github.benmanes.caffeine.cache.stats.StatsCounter;
import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Group;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.MeetingResult;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
import org.openjdk.jmh.annotations.Warmup;
import org.springframework.util.unit.DataSize;

/** One plan for one group, depending on what the cache already has. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 4, time = 1)
@Measurement(iterations = 5, time = 1)
@State(Scope.Benchmark)
public class CacheBenchmark {

    @Param({"300"})
    int stations;

    @Param({"2", "4", "8"})
    int people;

    @Param({"EVENING", "TOO_LONG"})
    Scenario scenario;

    private TimetableSnapshot snapshot;
    private Group group;
    private MeetingPlanner withGraph;
    private MeetingPlanner withSearches;
    private int round;

    @Setup
    public void prepare() {
        snapshot = new SyntheticNetwork(stations, Shape.DENSE, 1).read();
        group = Workload.groups(snapshot, scenario, people, 2, 1).getFirst();
        // Every search is larger than one byte, so none is kept.
        withGraph = planner(DataSize.ofBytes(1));
        withSearches = planner(DataSize.ofMegabytes(16));
    }

    private MeetingPlanner planner(DataSize searches) {
        RouterCacheProperties limits = new RouterCacheProperties(DataSize.ofMegabytes(256), searches, Duration.ofMinutes(10));
        return new MeetingPlanner(snapshot, new RouterCache(snapshot.timetable(), limits,
                StatsCounter.disabledStatsCounter(), StatsCounter.disabledStatsCounter()));
    }

    /** The cache is there but has nothing yet, as after a new timetable. */
    @Benchmark
    public MeetingResult emptyCache() {
        return group.plan(planner(DataSize.ofMegabytes(16)));
    }

    /** Another group has used the same date and buffer. */
    @Benchmark
    public MeetingResult graphCached() {
        return group.plan(withGraph);
    }

    /** One person has a new time that nobody has used before, and everyone else is unchanged. */
    @Benchmark
    public MeetingResult afterOneChange() {
        List<Participant> changed = new ArrayList<>(group.people());
        Participant first = changed.getFirst();
        // 3,600 different windows, all within a minute of the original, which is more than the cache can hold.
        round = (round + 1) % 3_600;
        changed.set(0, new Participant(first.name(), first.originId(), first.homeId(),
                first.availableFrom() + round % 60, first.homeBy() - round / 60, first.maxChanges()));
        return new Group(changed, group.minimumSeconds()).plan(withSearches);
    }

    /** The same group asks again. */
    @Benchmark
    public MeetingResult everythingCached() {
        return group.plan(withSearches);
    }
}
