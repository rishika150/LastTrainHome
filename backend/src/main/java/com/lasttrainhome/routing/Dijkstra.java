package com.lasttrainhome.routing;

import com.lasttrainhome.routing.EventGraph.Edges;
import java.util.Arrays;
import java.util.Comparator;
import java.util.PriorityQueue;

/**
 * Dijkstra's algorithm over events with fixed clock times.
 *
 * <p>Paths are compared by elapsed time, then by number of trains boarded. Every path to an event
 * takes the same elapsed time, because the event happens at one moment. So the queue's order finds
 * the nearest events first, and the only value to improve for each event is its boardings.
 * Searching backwards from home, remaining ties go to the path that reaches home earliest.
 *
 * <p>Following incoming edges instead of outgoing ones searches backwards in time.
 */
final class Dijkstra {

    static final int NONE = -1;

    private static final int UNREACHED = Integer.MAX_VALUE;

    private static final Comparator<Entry> BEST_FIRST =
            Comparator.comparingInt(Entry::elapsed)
                    .thenComparingInt(Entry::boardings)
                    .thenComparing(Comparator.comparingInt(Entry::margin).reversed())
                    .thenComparingInt(Entry::vertex);

    private Dijkstra() {
    }

    /**
     * Searches from the sources, which may lie at different distances from the start time.
     * Events beyond the elapsed or boarding limit are not reached.
     */
    static Result search(Edges edges, int[] times, Query query) {
        int[] fewestBoardings = new int[times.length];
        Arrays.fill(fewestBoardings, UNREACHED);
        int[] bestMargin = new int[times.length];
        int[] previous = new int[times.length];
        Arrays.fill(previous, NONE);
        int[] order = new int[times.length];
        int settled = 0;

        PriorityQueue<Entry> queue = new PriorityQueue<>(BEST_FIRST);
        for (int source : query.sources()) {
            int elapsed = Math.abs(times[source] - query.startTime());
            if (elapsed <= query.maxElapsed()) {
                fewestBoardings[source] = 0;
                bestMargin[source] = query.preferFarSources() ? elapsed : 0;
                queue.add(new Entry(elapsed, 0, bestMargin[source], source));
            }
        }

        while (!queue.isEmpty()) {
            Entry entry = queue.remove();
            int vertex = entry.vertex();
            if (entry.boardings() != fewestBoardings[vertex] || entry.margin() != bestMargin[vertex]) {
                continue; // A better path was found after this one was queued.
            }
            order[settled++] = vertex;

            for (int edge = edges.start()[vertex]; edge < edges.start()[vertex + 1]; edge++) {
                if (vertex == query.missedDeparture() && edges.boards()[edge]) {
                    continue;
                }
                int neighbour = edges.neighbour()[edge];
                int elapsed = entry.elapsed() + Math.abs(times[neighbour] - times[vertex]);
                int boardings = entry.boardings() + (edges.boards()[edge] ? 1 : 0);
                boolean better = boardings < fewestBoardings[neighbour]
                        || boardings == fewestBoardings[neighbour] && entry.margin() > bestMargin[neighbour];
                if (elapsed <= query.maxElapsed() && boardings <= query.maxBoardings() && better) {
                    fewestBoardings[neighbour] = boardings;
                    bestMargin[neighbour] = entry.margin();
                    previous[neighbour] = vertex;
                    queue.add(new Entry(elapsed, boardings, entry.margin(), neighbour));
                }
            }
        }
        return new Result(Arrays.copyOf(order, settled), previous, fewestBoardings);
    }

    /**
     * @param preferFarSources whether paths that are otherwise equal should use the source farthest
     *     from the start time. Backwards, that is the arrival home with the most time to spare.
     * @param missedDeparture a departure that cannot be boarded, or NONE
     */
    record Query(int[] sources, int startTime, int maxElapsed, int maxBoardings, boolean preferFarSources,
            int missedDeparture) {
    }

    /**
     * The events reached, nearest first. For every event it also gives the one before it on its best
     * path, or NONE, and the number of trains boarded.
     */
    record Result(int[] settled, int[] previous, int[] boardings) {
    }

    private record Entry(int elapsed, int boardings, int margin, int vertex) {
    }
}
