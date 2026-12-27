package com.lasttrainhome.routing;

import com.lasttrainhome.routing.EventGraph.Edges;
import java.util.Arrays;

/**
 * Dijkstra's algorithm over events with fixed clock times.
 *
 * <p>Paths are compared by elapsed time, then by number of trains boarded. Every path to an event
 * takes the same elapsed time, because the event happens at one moment. So the queue's order finds
 * the nearest events first, and the only value to improve for each event is its boardings.
 * Searching backwards from home, remaining ties go to the path that reaches home earliest.
 *
 * <p>Following incoming edges instead of outgoing ones searches backwards in time.
 *
 * <p>Events are settled in the order of the queue, so the first one that a passenger can use at a
 * station is the best for that station. The search ends as soon as every wanted station has one.
 */
final class Dijkstra {

    static final int NONE = -1;

    private static final int UNREACHED = Integer.MAX_VALUE;
    private static final int LONGEST_TIME = (1 << EventQueue.TIME_BITS) - 1;
    private static final int ONE_BOARDING = LONGEST_TIME + 1;

    private Dijkstra() {
    }

    /**
     * Searches from the sources, which may lie at different distances from the start time.
     * Events beyond the elapsed or boarding limit are not reached.
     */
    static Result search(EventGraph graph, Query query) {
        Edges edges = query.forwards() ? graph.outgoing() : graph.incoming();
        int[] times = graph.times();
        int[] eventOfStation = new int[graph.stationCount()];
        Arrays.fill(eventOfStation, NONE);
        int wanted = query.target() == NONE ? graph.stationCount() - (query.start() == NONE ? 0 : 1) : 1;
        int[] bestRank = new int[times.length];
        Arrays.fill(bestRank, UNREACHED);
        // Only read for events that were reached, so the other values do not matter.
        int[] previous = new int[times.length];

        EventQueue queue = new EventQueue();
        for (int source : query.sources()) {
            int elapsed = Math.abs(times[source] - query.startTime());
            if (elapsed <= query.maxElapsed()) {
                bestRank[source] = rank(0, query.forwards() ? 0 : elapsed);
                previous[source] = NONE;
                queue.add(EventQueue.entry(elapsed, bestRank[source], source));
            }
        }

        while (wanted > 0 && !queue.isEmpty()) {
            long entry = queue.remove();
            int vertex = EventQueue.vertex(entry);
            int rank = EventQueue.rank(entry);
            if (rank != bestRank[vertex]) {
                continue; // A better path was found after this one was queued.
            }
            int station = graph.isArrival(vertex) == query.forwards() ? graph.stationOf(vertex) : NONE;
            if (station != NONE && station != query.start() && eventOfStation[station] == NONE) {
                eventOfStation[station] = vertex;
                if (query.target() == NONE || query.target() == station) {
                    wanted--;
                }
            }

            int elapsedHere = EventQueue.elapsed(entry);
            for (int edge = edges.start()[vertex]; edge < edges.start()[vertex + 1]; edge++) {
                boolean boards = edges.boards()[edge];
                if (boards && (boardings(rank) == query.maxBoardings() || vertex == query.missedDeparture())) {
                    continue;
                }
                int neighbour = edges.neighbour()[edge];
                int elapsed = elapsedHere + Math.abs(times[neighbour] - times[vertex]);
                int newRank = boards ? rank + ONE_BOARDING : rank;
                if (elapsed <= query.maxElapsed() && newRank < bestRank[neighbour]) {
                    bestRank[neighbour] = newRank;
                    previous[neighbour] = vertex;
                    queue.add(EventQueue.entry(elapsed, newRank, neighbour));
                }
            }
        }
        return new Result(eventOfStation, previous, bestRank);
    }

    /** Combines what decides between paths to one event. Fewer boardings win, and then more time to spare. */
    private static int rank(int boardings, int timeToSpare) {
        return boardings * ONE_BOARDING + LONGEST_TIME - timeToSpare;
    }

    private static int boardings(int rank) {
        return rank / ONE_BOARDING;
    }

    /**
     * @param start the station where the search begins, which needs no journey, or NONE without trains
     * @param forwards whether to follow time. Backwards, paths that are otherwise equal use the source
     *     farthest from the start time, which is the arrival home with the most time to spare
     * @param missedDeparture a departure that cannot be boarded, or NONE
     * @param target the only station that matters, or NONE to find all of them
     */
    record Query(int[] sources, int start, int startTime, int maxElapsed, int maxBoardings,
            boolean forwards, int missedDeparture, int target) {
    }

    /**
     * The best event for every station, or NONE, and for each event on the way there the one before it,
     * or NONE.
     */
    record Result(int[] eventOfStation, int[] previous, int[] ranks) {

        /** The number of trains boarded on the way to an event that was reached. */
        int boardings(int event) {
            return Dijkstra.boardings(ranks[event]);
        }
    }
}
