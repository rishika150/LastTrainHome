package com.lasttrainhome.routing;

import com.lasttrainhome.transit.StopTime;
import com.lasttrainhome.transit.TrainRun;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * A time-expanded graph of the trains available on one travel date.
 *
 * <p>A hop is one train travelling between two consecutive stops. Each hop has two vertices:
 * <ul>
 *   <li><b>wait</b>: on the platform at the moment the hop's train departs;
 *   <li><b>arrive</b>: on board as the train reaches the next stop.
 * </ul>
 *
 * <p>Four kinds of edge connect them, and each takes the time between its two vertices:
 * <ul>
 *   <li>board: a wait vertex to the arrive vertex of the same hop;
 *   <li>stay: an arrive vertex to the same train's next arrive vertex;
 *   <li>change: an arrive vertex to the first departure that can still be caught there;
 *   <li>wait: a wait vertex to the next departure from the same station.
 * </ul>
 *
 * <p>Changing trains takes no time yet, so journeys with changes are not ready to show to anyone.
 * The graph never changes after construction and can be shared between searches.
 */
final class EventGraph {

    static final int NONE = -1;

    private static final Comparator<Hop> BY_STATION_THEN_DEPARTURE =
            Comparator.comparing((Hop hop) -> hop.from().stationId())
                    .thenComparingInt(hop -> hop.from().departure())
                    .thenComparing(hop -> hop.run().tripId())
                    .thenComparing(hop -> hop.run().serviceDate())
                    .thenComparingInt(Hop::stopIndex);

    /** Sorted by station and departure. Hop h has wait vertex h and arrive vertex h + hops.size(). */
    private final List<Hop> hops;
    private final Map<String, Block> waitsByStation = new HashMap<>();
    private final int[] times;
    private final Edges outgoing;
    private final Edges incoming;

    EventGraph(List<TrainRun> runs) {
        List<Hop> inTravelOrder = new ArrayList<>();
        for (TrainRun run : runs) {
            for (int stop = 0; stop + 1 < run.stopTimes().size(); stop++) {
                inTravelOrder.add(new Hop(run, stop));
            }
        }
        int[] sorted = IntStream.range(0, inTravelOrder.size()).boxed()
                .sorted(Comparator.comparing(inTravelOrder::get, BY_STATION_THEN_DEPARTURE))
                .mapToInt(Integer::intValue)
                .toArray();
        hops = IntStream.of(sorted).mapToObj(inTravelOrder::get).toList();

        times = new int[2 * hops.size()];
        for (int hop = 0; hop < hops.size(); hop++) {
            times[waitVertex(hop)] = hops.get(hop).from().departure();
            times[arriveVertex(hop)] = hops.get(hop).to().arrival();
            Block single = new Block(hop, hop + 1);
            waitsByStation.merge(hops.get(hop).from().stationId(), single,
                    (block, next) -> new Block(block.start(), next.end()));
        }

        EdgeList edges = connect(sorted);
        outgoing = edges.groupBy(edges.from, edges.to, times.length);
        incoming = edges.groupBy(edges.to, edges.from, times.length);
    }

    private EdgeList connect(int[] sorted) {
        int[] position = new int[sorted.length];
        for (int hop = 0; hop < sorted.length; hop++) {
            position[sorted[hop]] = hop;
        }
        EdgeList edges = new EdgeList(4 * hops.size());
        for (int hop = 0; hop < hops.size(); hop++) {
            Hop current = hops.get(hop);
            edges.add(waitVertex(hop), arriveVertex(hop), true);

            if (hop + 1 < waitsByStation.get(current.from().stationId()).end()) {
                edges.add(waitVertex(hop), waitVertex(hop + 1), false);
            }
            if (current.hasNext()) {
                // In travel order, a train's next hop directly follows the current one.
                edges.add(arriveVertex(hop), arriveVertex(position[sorted[hop] + 1]), false);
            }
            int departure = firstWait(current.to().stationId(), current.to().arrival());
            if (departure != NONE) {
                edges.add(arriveVertex(hop), departure, false);
            }
        }
        return edges;
    }

    /** The first departure from a station at or after a time, or NONE. */
    int firstWait(String stationId, int time) {
        Block block = waitsByStation.get(stationId);
        if (block == null) {
            return NONE;
        }
        int low = block.start();
        int high = block.end();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (times[waitVertex(middle)] < time) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low < block.end() ? waitVertex(low) : NONE;
    }

    /** Every arrival at a station between two times, both included. */
    int[] arrivals(String stationId, int from, int until) {
        return IntStream.range(0, hops.size())
                .filter(hop -> hops.get(hop).to().stationId().equals(stationId))
                .map(this::arriveVertex)
                .filter(vertex -> times[vertex] >= from && times[vertex] <= until)
                .toArray();
    }

    boolean isArrival(int vertex) {
        return vertex >= hops.size();
    }

    String stationId(int vertex) {
        return isArrival(vertex) ? hop(vertex).to().stationId() : hop(vertex).from().stationId();
    }

    TrainRun train(int vertex) {
        return hop(vertex).run();
    }

    int[] times() {
        return times;
    }

    Edges outgoing() {
        return outgoing;
    }

    Edges incoming() {
        return incoming;
    }

    private Hop hop(int vertex) {
        return hops.get(isArrival(vertex) ? vertex - hops.size() : vertex);
    }

    private int waitVertex(int hop) {
        return hop;
    }

    private int arriveVertex(int hop) {
        return hop + hops.size();
    }

    private record Hop(TrainRun run, int stopIndex) {

        StopTime from() {
            return run.stopTimes().get(stopIndex);
        }

        StopTime to() {
            return run.stopTimes().get(stopIndex + 1);
        }

        boolean hasNext() {
            return stopIndex + 2 < run.stopTimes().size();
        }
    }

    /** A station's departures, from start up to but not including end. */
    private record Block(int start, int end) {
    }

    /**
     * Edges grouped by vertex. The edges of vertex v are at positions start[v] up to but not
     * including start[v + 1]. Plain arrays avoid creating an object for every edge.
     */
    record Edges(int[] start, int[] neighbour, boolean[] boards) {
    }

    private static final class EdgeList {

        private final int[] from;
        private final int[] to;
        private final boolean[] boards;
        private int size;

        EdgeList(int capacity) {
            from = new int[capacity];
            to = new int[capacity];
            boards = new boolean[capacity];
        }

        void add(int source, int target, boolean boarding) {
            from[size] = source;
            to[size] = target;
            boards[size++] = boarding;
        }

        Edges groupBy(int[] key, int[] other, int vertexCount) {
            int[] start = new int[vertexCount + 1];
            for (int edge = 0; edge < size; edge++) {
                start[key[edge] + 1]++;
            }
            for (int vertex = 0; vertex < vertexCount; vertex++) {
                start[vertex + 1] += start[vertex];
            }
            int[] next = start.clone();
            int[] neighbour = new int[size];
            boolean[] grouped = new boolean[size];
            for (int edge = 0; edge < size; edge++) {
                int slot = next[key[edge]]++;
                neighbour[slot] = other[edge];
                grouped[slot] = boards[edge];
            }
            return new Edges(start, neighbour, grouped);
        }
    }
}
