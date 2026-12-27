package com.lasttrainhome.planning;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Group;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/** A complete plan without the web application or a cache. One operation is one plan. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 4, time = 2)
@Measurement(iterations = 5, time = 2)
@State(Scope.Benchmark)
public class PlanBenchmark {

    private static final int GROUPS = 4;

    @Param({"50", "150", "300", "500"})
    int stations;

    @Param({"DENSE"})
    Shape shape;

    @Param({"2", "4", "8"})
    int people;

    @Param({"2"})
    int maxChanges;

    @Param({"EVENING", "TOO_LONG"})
    Scenario scenario;

    private TimetableSnapshot snapshot;
    private List<Group> groups;

    @Setup
    public void prepare() {
        snapshot = new SyntheticNetwork(stations, shape, 1).read();
        groups = Workload.groups(snapshot, scenario, people, maxChanges, GROUPS);
    }

    @Benchmark
    @OperationsPerInvocation(GROUPS)
    public void plan(Blackhole blackhole) {
        for (Group group : groups) {
            blackhole.consume(group.plan(new MeetingPlanner(snapshot)));
        }
    }
}
