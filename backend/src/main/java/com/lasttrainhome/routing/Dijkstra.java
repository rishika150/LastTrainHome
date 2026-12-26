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
 *
 * <p>Following incoming edges instead of outgoing ones searches backwards in time.
 */
final class Dijkstra {

    private static final int UNREACHED = Integer.MAX_VALUE;

    private static final Comparator<Entry> NEAREST_THEN_FEWEST_BOARDINGS =
            Comparator.comparingInt(Entry::elapsed)
                    .thenComparingInt(Entry::boardings)
                    .thenComparingInt(Entry::vertex);

    private Dijkstra() {
    }

    /**
     * Searches from the sources, which may lie at different distances from the start time.
     * Events beyond the elapsed or boarding limit are not reached.
     */
    static Result search(Edges edges, int[] times, int[] sources, int startTime, int maxElapsed, int maxBoardings) {
        int[] fewestBoardings = new int[times.length];
        Arrays.fill(fewestBoardings, UNREACHED);
        int[] order = new int[times.length];
        int settled = 0;

        PriorityQueue<Entry> queue = new PriorityQueue<>(NEAREST_THEN_FEWEST_BOARDINGS);
        for (int source : sources) {
            int elapsed = Math.abs(times[source] - startTime);
            if (elapsed <= maxElapsed) {
                fewestBoardings[source] = 0;
                queue.add(new Entry(elapsed, 0, source));
            }
        }

        while (!queue.isEmpty()) {
            Entry entry = queue.remove();
            int vertex = entry.vertex();
            if (entry.boardings() > fewestBoardings[vertex]) {
                continue; // A path with fewer boardings was found after this one was queued.
            }
            order[settled++] = vertex;

            for (int edge = edges.start()[vertex]; edge < edges.start()[vertex + 1]; edge++) {
                int neighbour = edges.neighbour()[edge];
                int elapsed = entry.elapsed() + Math.abs(times[neighbour] - times[vertex]);
                int boardings = entry.boardings() + (edges.boards()[edge] ? 1 : 0);
                if (elapsed <= maxElapsed && boardings <= maxBoardings && boardings < fewestBoardings[neighbour]) {
                    fewestBoardings[neighbour] = boardings;
                    queue.add(new Entry(elapsed, boardings, neighbour));
                }
            }
        }
        return new Result(Arrays.copyOf(order, settled), fewestBoardings);
    }

    /** The events reached, nearest first, and the fewest boardings needed for each. */
    record Result(int[] settled, int[] fewestBoardings) {
    }

    private record Entry(int elapsed, int boardings, int vertex) {
    }
}
