package com.lasttrainhome.routing;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.benchmark.Workload;
import com.lasttrainhome.benchmark.Workload.Scenario;
import com.lasttrainhome.planning.Participant;
import com.lasttrainhome.routing.PointToPointRouter.Work;
import com.lasttrainhome.transit.Station;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Prints what can be counted instead of timed: the size of each graph, the work of both search
 * strategies for groups of eight, and the memory that graphs and searches keep.
 */
public final class GraphReport {

    private static final int PEOPLE = 8;
    private static final int SEARCHES = 200;
    private static final int EARLY_MORNING = 28 * 3600;

    private GraphReport() {
    }

    public static void main(String[] arguments) {
        System.out.println("stations,vertices,edges,timetable_mb,graph_mb,graph_estimate_mb,evening_vertices,evening_graph_mb,"
                + "evening_graph_estimate_mb,search_kb,search_estimate_kb,searches_all,searches_each,settled_all,settled_each,edges_all,edges_each");
        for (int stations : new int[] {50, 150, 300, 500}) {
            report(stations);
        }
    }

    private static void report(int stations) {
        SyntheticNetwork network = new SyntheticNetwork(stations, Shape.DENSE, 1);
        network.read();
        long empty = usedBytes();
        TimetableSnapshot snapshot = network.read();
        long timetableBytes = usedBytes() - empty;

        long before = usedBytes();
        GraphRouter router = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
        long graphBytes = usedBytes() - before;

        // What the application uses for a group whose deadlines are before 03:30.
        before = usedBytes();
        GraphRouter evening = new GraphRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS, EARLY_MORNING);
        long eveningBytes = usedBytes() - before;
        int eveningVertices = new EventGraph(snapshot.timetable().runsFor(SyntheticNetwork.DATE, EARLY_MORNING),
                snapshot.timetable().transfers(), Workload.BUFFER_SECONDS).times().length;

        List<Participant> people = Workload.groups(snapshot, Scenario.EVENING, PEOPLE, 2, 1).getFirst().people();
        before = usedBytes();
        List<JourneySearch> kept = new ArrayList<>();
        for (int i = 0; i < SEARCHES; i++) {
            Participant person = people.get(i % PEOPLE);
            kept.add(router.earliestArrivals(person.originId(), person.availableFrom(), person.homeBy(), person.maxChanges()));
        }
        long searchBytes = (usedBytes() - before) / SEARCHES;
        long estimate = kept.stream().mapToLong(JourneySearch::estimatedBytes).sum() / SEARCHES;

        PointToPointRouter each = new PointToPointRouter(snapshot.timetable(), SyntheticNetwork.DATE, Workload.BUFFER_SECONDS);
        long settled = 0;
        long examined = 0;
        for (Participant person : people) {
            for (boolean forwards : new boolean[] {true, false}) {
                Work work = each.searchAll(forwards ? person.originId() : person.homeId(), forwards,
                        person.availableFrom(), person.homeBy(), person.maxChanges());
                settled += work.settledEvents();
                examined += work.examinedEdges();
            }
        }
        Work start = each.work();
        for (Participant person : people) {
            for (Station station : snapshot.timetable().stations()) {
                each.earliestArrival(person.originId(), station.id(), person.availableFrom(), person.homeBy(), person.maxChanges());
                each.latestDeparture(station.id(), person.homeId(), person.availableFrom(), person.homeBy(), person.maxChanges());
            }
        }
        Work end = each.work();
        EventGraph graph = new EventGraph(
                snapshot.timetable().runsFor(SyntheticNetwork.DATE), snapshot.timetable().transfers(), Workload.BUFFER_SECONDS);
        System.out.printf("%d,%d,%d,%.1f,%.1f,%.1f,%d,%.1f,%.1f,%.1f,%.1f,%d,%d,%d,%d,%d,%d%n", stations, graph.times().length,
                graph.outgoing().neighbour().length, mb(timetableBytes), mb(graphBytes), mb(router.estimatedBytes()),
                eveningVertices, mb(eveningBytes), mb(evening.estimatedBytes()),
                searchBytes / 1024.0, estimate / 1024.0, 2 * PEOPLE, end.searches() - start.searches(),
                settled, end.settledEvents() - start.settledEvents(), examined, end.examinedEdges() - start.examinedEdges());
        // Uses the objects after the measurements, so that they cannot be collected earlier.
        if (kept.isEmpty() || !snapshot.timetable().hasStation(people.getFirst().originId())) {
            throw new IllegalStateException();
        }
    }

    private static double mb(long bytes) {
        return bytes / 1024.0 / 1024.0;
    }

    /** Live objects only. Several collections are needed before the figure stops changing. */
    private static long usedBytes() {
        for (int i = 0; i < 4; i++) {
            System.gc();
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }
}
