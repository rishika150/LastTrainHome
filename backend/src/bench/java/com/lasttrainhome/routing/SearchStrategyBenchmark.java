package com.lasttrainhome.routing;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.TimetableSnapshot;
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
import org.openjdk.jmh.infra.Blackhole;

/**
 * Finds the times to and from every station for one group, in two ways that give the same answer.
 * Both have their graph ready. PointToPointTest checks that the answers are equal.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@State(Scope.Benchmark)
public class SearchStrategyBenchmark {

    @Param({"50", "150", "300", "500"})
    int stations;

    @Param({"2", "4", "8"})
    int people;

    private List<Station> places;
    private List<Participant> group;
    private GraphRouter router;
    private PointToPointRouter pointToPoint;

    @Setup
    public void prepare() {
        TimetableSnapshot snapshot = new SyntheticNetwork(stations, Shape.DENSE, 1).read();
        places = snapshot.timetable().stations();
        group = Workload.groups(snapshot, Scenario.EVENING, people, 2, 1).getFirst().people();
        router = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
        pointToPoint = new PointToPointRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
    }

    @Benchmark
    public void oneSearchForAllStations(Blackhole blackhole) {
        for (Participant person : group) {
            blackhole.consume(router.earliestArrivals(
                    person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
            blackhole.consume(router.latestDepartures(
                    person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
        }
    }

    @Benchmark
    public void oneSearchForEachStation(Blackhole blackhole) {
        for (Participant person : group) {
            for (Station place : places) {
                blackhole.consume(pointToPoint.earliestArrival(
                        person.originId(), place.id(), person.availableFrom(), person.homeBy(), person.maxChanges()));
                blackhole.consume(pointToPoint.latestDeparture(
                        place.id(), person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
            }
        }
    }
}
