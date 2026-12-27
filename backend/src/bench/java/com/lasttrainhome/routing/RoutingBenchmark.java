package com.lasttrainhome.routing;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Group;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.planning.Meeting;
import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.planning.Participant;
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

/** The parts of a request, each on its own. One operation is one graph, one search or one journey. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 4, time = 1)
@Measurement(iterations = 5, time = 1)
@State(Scope.Benchmark)
public class RoutingBenchmark {

    /** Eight people, so that the average covers journeys from different parts of the network. */
    private static final int PEOPLE = 8;

    @Param({"50", "150", "300", "500"})
    int stations;

    private TimetableSnapshot snapshot;
    private GraphRouter router;
    private List<Participant> people;
    private String meetingId;
    private List<JourneySearch> homeward;
    /** A journey home that changes trains, and whose connection can be missed. */
    private Journey withChange;
    private Participant traveller;

    @Setup
    public void prepare() {
        snapshot = new SyntheticNetwork(stations, Shape.DENSE, 1).read();
        router = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
        Group group = Workload.groups(snapshot, Scenario.EVENING, PEOPLE, 2, 1).getFirst();
        people = group.people();
        Meeting best = group.plan(new MeetingPlanner(snapshot)).meetings().getFirst();
        meetingId = best.station().id();
        homeward = people.stream().map(this::searchHome).toList();
        for (Participant person : people) {
            Journey journey = searchHome(person).journey(meetingId);
            if (withChange == null && !journey.changes().isEmpty()) {
                withChange = journey;
                traveller = person;
            }
        }
    }

    @Benchmark
    public GraphRouter buildGraph() {
        return new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
    }

    @Benchmark
    @OperationsPerInvocation(PEOPLE)
    public void forwardSearch(Blackhole blackhole) {
        for (Participant person : people) {
            blackhole.consume(router.earliestArrivals(
                    person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
        }
    }

    @Benchmark
    @OperationsPerInvocation(PEOPLE)
    public void reverseSearch(Blackhole blackhole) {
        for (Participant person : people) {
            blackhole.consume(searchHome(person));
        }
    }

    @Benchmark
    @OperationsPerInvocation(PEOPLE)
    public void buildJourney(Blackhole blackhole) {
        for (JourneySearch search : homeward) {
            blackhole.consume(search.journey(meetingId));
        }
    }

    @Benchmark
    public Object missedConnection() {
        return router.afterMissing(withChange, 0, traveller.homeBy(), traveller.maxChanges());
    }

    private JourneySearch searchHome(Participant person) {
        return router.latestDepartures(person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges());
    }
}
