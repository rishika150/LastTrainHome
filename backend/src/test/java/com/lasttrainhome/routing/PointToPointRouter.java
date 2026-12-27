package com.lasttrainhome.routing;

import com.lasttrainhome.routing.EventGraph.Edges;
import com.lasttrainhome.transit.Timetable;
import java.time.LocalDate;

/**
 * The straightforward way to compare meeting stations, for comparison with the router: one search for
 * each station and direction.
 *
 * <p>It is meant to be a fair opponent. It uses the same graph and the same kind of queue, stops as soon
 * as its one station is settled, and marks events with the number of the search, so that it never has
 * to clear arrays as large as the graph.
 */
public final class PointToPointRouter {

    public static final int UNREACHABLE = Integer.MIN_VALUE;

    /** How much has been done since the router was made. */
    public record Work(long searches, long settledEvents, long examinedEdges) {
    }

    private final EventGraph graph;
    private final int[] boardings;
    /** The number of the last search that reached each event. */
    private final int[] reachedBy;
    private final EventQueue queue = new EventQueue();
    private int search;
    private int changes;
    private long settledEvents;
    private long examinedEdges;

    public PointToPointRouter(Timetable timetable, LocalDate travelDate, int bufferSeconds) {
        graph = new EventGraph(timetable.runsFor(travelDate), timetable.transfers(), bufferSeconds);
        boardings = new int[graph.times().length];
        reachedBy = new int[graph.times().length];
    }

    /** The earliest arrival at one station, or UNREACHABLE. */
    public int earliestArrival(String originId, String destinationId, int from, int until, int maxChanges) {
        return originId.equals(destinationId) ? stay(from) : search(graph.outgoing(), true,
                graph.firstWaits(originId, from), graph.station(destinationId), from, until - from, maxChanges + 1);
    }

    /** The latest departure from one station that reaches home in time, or UNREACHABLE. */
    public int latestDeparture(String originId, String homeId, int from, int until, int maxChanges) {
        return originId.equals(homeId) ? stay(until) : search(graph.incoming(), false,
                graph.arrivals(homeId, from, until), graph.station(originId), until, until - from, maxChanges + 1);
    }

    /** The changes of train on the way found by the last search. */
    public int changes() {
        return changes;
    }

    public Work work() {
        return new Work(search, settledEvents, examinedEdges);
    }

    /** Does the same as the router's search for every station, to count the work of that search. */
    Work searchAll(String stationId, boolean forwards, int from, int until, int maxChanges) {
        long settledBefore = settledEvents;
        long examinedBefore = examinedEdges;
        boolean[] found = new boolean[graph.stationCount()];
        int start = graph.station(stationId);
        int[] missing = {graph.stationCount() - 1};
        run(forwards ? graph.outgoing() : graph.incoming(), forwards,
                forwards ? graph.firstWaits(stationId, from) : graph.arrivals(stationId, from, until),
                forwards ? from : until, until - from, maxChanges + 1, vertex -> {
                    int station = graph.stationOf(vertex);
                    if (station != start && !found[station]) {
                        found[station] = true;
                        missing[0]--;
                    }
                    return missing[0] == 0;
                });
        return new Work(1, settledEvents - settledBefore, examinedEdges - examinedBefore);
    }

    private int stay(int time) {
        changes = 0;
        return time;
    }

    private int search(Edges edges, boolean forwards, int[] sources, int target, int start, int maxElapsed, int maxBoardings) {
        int event = run(edges, forwards, sources, start, maxElapsed, maxBoardings, vertex -> graph.stationOf(vertex) == target);
        if (event == Dijkstra.NONE) {
            return UNREACHABLE;
        }
        changes = boardings[event] - 1;
        return graph.times()[event];
    }

    private interface Goal {
        boolean isReachedAt(int vertex);
    }

    /** Settles events nearest first until one meets the goal, and returns it. */
    private int run(Edges edges, boolean forwards, int[] sources, int start, int maxElapsed, int maxBoardings, Goal goal) {
        search++;
        queue.clear();
        int[] times = graph.times();
        for (int source : sources) {
            int elapsed = Math.abs(times[source] - start);
            if (elapsed <= maxElapsed) {
                reachedBy[source] = search;
                boardings[source] = 0;
                queue.add(EventQueue.entry(elapsed, 0, source));
            }
        }
        while (!queue.isEmpty()) {
            long entry = queue.remove();
            int vertex = EventQueue.vertex(entry);
            int boarded = EventQueue.rank(entry);
            if (boarded != boardings[vertex]) {
                continue;
            }
            settledEvents++;
            if (graph.isArrival(vertex) == forwards && graph.stationOf(vertex) != Dijkstra.NONE && goal.isReachedAt(vertex)) {
                return vertex;
            }
            for (int edge = edges.start()[vertex]; edge < edges.start()[vertex + 1]; edge++) {
                examinedEdges++;
                int neighbour = edges.neighbour()[edge];
                int elapsed = EventQueue.elapsed(entry) + Math.abs(times[neighbour] - times[vertex]);
                int count = boarded + (edges.boards()[edge] ? 1 : 0);
                if (elapsed <= maxElapsed && count <= maxBoardings
                        && (reachedBy[neighbour] != search || count < boardings[neighbour])) {
                    reachedBy[neighbour] = search;
                    boardings[neighbour] = count;
                    queue.add(EventQueue.entry(elapsed, count, neighbour));
                }
            }
        }
        return Dijkstra.NONE;
    }
}
